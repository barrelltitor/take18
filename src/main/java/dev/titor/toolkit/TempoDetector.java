package dev.titor.toolkit;

import java.io.*;
import java.util.Arrays;
import static java.lang.Math.*;

/** Estimate a regular pulse in a saved mono PCM16 take. Never changes the source. */
final class TempoDetector {
    static final class Result {
        final int bpm,beatMs;
        Result(int bpm,int beatMs){this.bpm=bpm;this.beatMs=beatMs;}
    }
    private static final int HZ=200, HOP=Signal.RATE/HZ;
    static Result detect(File file)throws IOException{
        double[] attack=new double[60*HZ];
        byte[] pcm=new byte[HOP*2];
        int n=0,previous=0;
        double level=0,edge=0;
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            while(n<attack.length){
                try{in.readFully(pcm);}catch(EOFException end){break;}
                double power=0,treble=0;
                for(int i=0;i<pcm.length;i+=2){
                    int x=(pcm[i]&255)|(pcm[i+1]<<8);
                    double delta=x-previous;
                    previous=x;power+=x*x;treble+=delta*delta;
                }
                // Compare energy and high-frequency attacks to the preceding 35 ms.
                double a=log1p(power/(HOP*4096.0)),b=log1p(treble/(HOP*1024.0));
                attack[n++]=max(0,a-level)+.7*max(0,b-edge);
                level+=(a-level)/7;edge+=(b-edge)/7;
            }
        }
        if(n<2*HZ)return null;
        double[] sorted=Arrays.copyOf(attack,n);
        Arrays.sort(sorted);
        double threshold=max(.45,max(sorted[n*9/10]*.55,sorted[n*99/100]*.14));
        double[] pulse=new double[n];
        int first=-1,last=-1,peaks=0;
        for(int i=0;i<n;i++){
            if(attack[i]<threshold)continue;
            int k=i;
            for(int j=max(0,i-12);j<=min(n-1,i+12);j++)if(attack[j]>attack[k])k=j;
            if(k!=i)continue;
            if(first<0)first=i;
            last=i;peaks++;
            for(int j=max(0,i-5);j<=min(n-1,i+5);j++)
                pulse[j]=sqrt(attack[i])*(1-abs(j-i)/6.0);
            i+=12;
        }
        if(peaks<4||last-first<HZ)return null;
        // Score several periods. An isolated pair of transients is insufficient.
        double energy=0;
        for(double x:pulse)energy+=x*x;
        double[] correlation=new double[min(n,8*HZ+2)];
        for(int lag=1;lag<correlation.length;lag++){
            double sum=0;
            for(int j=lag;j<n;j++)sum+=pulse[j]*pulse[j-lag];
            correlation[lag]=sum/energy;
        }
        double best=0;
        int bpm=0;
        for(int candidate=30;candidate<=260;candidate++){
            double period=60.0*HZ/candidate;
            if(period*2.7>last-first)continue;
            double one=at(correlation,period);
            double score=one+.65*at(correlation,2*period)+.42*at(correlation,3*period)
                    +.32*at(correlation,4*period)+.20*at(correlation,period/2);
            boolean regular=one>.72&&abs((last-first)/period-(peaks-1))<.04*peaks;
            if(candidate>170&&!regular)score*=.82;
            if(regular)score*=1.24;
            if(score>best&&one>.19){best=score;bpm=candidate;}
        }
        if(best<.54)return null;
        double period=60.0*HZ/bpm,weight=0;
        int anchor=first;
        // Prefer a strong early attack on the dominant beat grid, including count-in silence.
        for(int i=first;i<=min(last,first+8*HZ);i++){
            if(pulse[i]==0)continue;
            double score=pulse[i]*.35;
            for(double p=i;p<n&&p<i+16*period;p+=period)score+=at(pulse,p);
            if(score>weight*1.12){weight=score;anchor=i;}
        }
        return new Result(bpm,anchor*(1000/HZ));
    }
    private static double at(double[] values,double position){
        int i=(int)position;
        return i+1>=values.length?0:values[i]+(position-i)*(values[i+1]-values[i]);
    }
}
