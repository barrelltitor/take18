package dev.titor.toolkit;

import java.io.*;
import java.util.Arrays;
import static java.lang.Math.*;

/** Reversible noise suppression for stored mono takes. No writes or delay in capture. */
final class RoomNoise {
    static final String[] LEVELS={"Off","Light","Medium","Strong"};
    private static final double[] FLOOR={1,.49,.25,.12};
    private static final int N=1024,HOP=N/2;
    // AudioRecord can deliver silence or a few bits of dither until a route
    // opens. Don't use those blocks to estimate what the room sounds like.
    private static final int GATED_RMS=12;
    private static final double[] WINDOW=new double[N];
    private static final Spectrum FFT=new Spectrum(N);
    static {for(int i=0;i<N;i++)WINDOW[i]=sin(PI*(i+.5)/N);}

    interface Input {void read(long start,double[] data)throws IOException;}
    static final class Profile {
        private final double[] noise=new double[HOP+1];
    }

    // Both 50 Hz and 60 Hz complete whole cycles in 100 ms. Only relax the
    // bass protection for a quiet fundamental AND overtone. Require phase
    // agreement over adjacent windows and similar levels across the take.
    // Buffer gaps can change the absolute phase between distant windows.
    private static final int PERIOD=Signal.RATE/10;
    private static final double[] SINE=new double[PERIOD];
    static {for(int i=0;i<PERIOD;i++)SINE[i]=sin(2*PI*i/PERIOD);}
    private static boolean steadyHum(RandomAccessFile source,long frames)throws IOException{
        int n=(int)min(10,frames/PERIOD-1);
        if(n<4)return false;
        double[][] magnitude=new double[4][n];
        byte[] raw=new byte[PERIOD*4];
        int used=0;
        for(int slice=0;slice<n;slice++){
            long start=(frames-2*PERIOD)*slice/(n-1);
            source.seek(start*2);source.readFully(raw);
            long energy=0;
            for(int i=0;i<raw.length;i+=2){
                int v=(raw[i]&255)|(raw[i+1]<<8);
                energy+=(long)v*v;
            }
            if(energy<2*PERIOD*GATED_RMS*GATED_RMS)continue;
            for(int f=0;f<4;f++){
                int cycles=(5+f/2)*(1+f%2),phase=0;
                double a=0,b=0,c=0,d=0;
                for(int i=0;i<PERIOD*2;i+=2){
                    int v=(raw[i]&255)|(raw[i+1]<<8),j=i+PERIOD*2;
                    int w=(raw[j]&255)|(raw[j+1]<<8);
                    double sin=SINE[phase],cos=SINE[(phase+PERIOD/4)%PERIOD];
                    a+=v*sin;b+=v*cos;c+=w*sin;d+=w*cos;
                    phase+=cycles;if(phase>=PERIOD)phase-=PERIOD;
                }
                double size=hypot(a+c,b+d)/PERIOD;
                if(hypot(a-c,b-d)<size*PERIOD*(f%2==0?.14:.24))magnitude[f][used]=size;
            }
            used++;
        }
        if(used<4)return false;
        for(int f=0;f<4;f+=2)for(int j=0;j<used;j++){
            double root=magnitude[f][j],second=magnitude[f+1][j];
            if(root<20||root>750||second<root*.10||second>root*.90)continue;
            int steady=0;
            for(int k=0;k<used;k++){
                if(abs(magnitude[f][k]-root)<root*.28&&abs(magnitude[f+1][k]-second)<second*.36)steady++;
            }
            if(steady>=4&&steady*5>=used*3)return true;
        }
        return false;
    }

    // Sample bounded, evenly spaced slices. A lower quartile per band doesn't
    // require recording a second of silence before the first note.
    static Profile analyze(File file)throws IOException{
        Profile profile=new Profile();
        try(RandomAccessFile source=new RandomAccessFile(file,"r")){
            long frames=source.length()/2;
            int slices=(int)min(24,frames/N);
            if(slices<4)return profile;
            double[][] power=new double[HOP+1][slices];
            byte[] pcm=new byte[N*2];
            double[] real=new double[N],imag=new double[N];
            int used=0;
            for(int j=0;j<slices;j++){
                source.seek(2*((frames-N)*j/(slices-1)));
                source.readFully(pcm);
                long energy=0;
                for(int i=0;i<N;i++){
                    int v=(pcm[2*i]&255)|(pcm[2*i+1]<<8);
                    real[i]=v*WINDOW[i];energy+=(long)v*v;
                }
                if(energy<N*GATED_RMS*GATED_RMS)continue;
                Arrays.fill(imag,0);FFT.transform(real,imag,false);
                for(int k=0;k<=HOP;k++)power[k][used]=real[k]*real[k]+imag[k]*imag[k];
                used++;
            }
            if(used<4)return profile;
            double[] base=new double[HOP+1],near=new double[11];
            for(int k=0;k<=HOP;k++){
                Arrays.sort(power[k],0,used);
                base[k]=power[k][used/4]*3.2;
            }
            // A sustained note isn't a noise sample. Limit narrow peaks to
            // the neighbouring floor and keep loud musical passages intact.
            boolean hum=steadyHum(source,frames);
            for(int k=0;k<=HOP;k++){
                for(int i=0;i<near.length;i++)near[i]=base[max(0,min(HOP,k+i-5))];
                Arrays.sort(near);
                double local=max(base[k],near[5]*.65);
                profile.noise[k]=hum&&k<=3?min(1.6e10,base[k]):
                    min(800.0*800*HOP,min(local,near[5]*3));
            }
        }
        return profile;
    }

    private final double[] real=new double[N],imag=new double[N],energy=new double[HOP+1];
    private final double[] previous=new double[HOP],output=new double[HOP];
    private final Profile profile;
    private final Input input;
    private long position=-1;
    private int level;
    final int[] samples=new int[Timeline.BLOCK];

    RoomNoise(Profile profile,Input input){this.profile=profile;this.input=input;}

    // Windows are anchored to the source file, never to the mixer cursor.
    // Reconstruct the preceding half-window on a seek, loop or sync change.
    void render(long start,int count,int strength)throws IOException{
        int copied=0;
        while(copied<count){
            long at=start+copied;
            int offset=(int)(at%HOP);
            long hop=at-offset;
            if(position!=hop||strength!=level){
                if(position!=hop-HOP||strength!=level)process(hop-HOP,strength);
                process(hop,strength);
                position=hop;level=strength;
            }
            int n=min(HOP-offset,count-copied);
            for(int i=0;i<n;i++)samples[copied+i]=(int)round(output[offset+i]);
            copied+=n;
        }
    }
    private void process(long start,int strength)throws IOException{
        input.read(start,real);
        for(int i=0;i<N;i++)real[i]*=WINDOW[i];
        Arrays.fill(imag,0);
        FFT.transform(real,imag,false);
        for(int k=0;k<=HOP;k++)energy[k]=real[k]*real[k]+imag[k]*imag[k];
        double low=FLOOR[strength];
        for(int k=0;k<=HOP;k++){
            // Link neighbouring bins so individual random peaks don't burble.
            int a=max(0,k-1),b=min(HOP,k+1);
            double signal=energy[a]+2*energy[k]+energy[b];
            double noise=profile.noise[a]+2*profile.noise[k]+profile.noise[b];
            double x=noise<1?1:min(1,max(0,(signal/noise-1.6)/(3+strength)));
            double gain=low+(1-low)*x*x*(3-2*x);
            real[k]*=gain;imag[k]*=gain;
            if(k!=0&&k!=HOP){real[N-k]*=gain;imag[N-k]*=gain;}
        }
        FFT.transform(real,imag,true);
        for(int i=0;i<HOP;i++){
            output[i]=previous[i]+WINDOW[i]*real[i];
            previous[i]=WINDOW[i+HOP]*real[i+HOP];
        }
    }
}
