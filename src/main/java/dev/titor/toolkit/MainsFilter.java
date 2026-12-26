package dev.titor.toolkit;

import static java.lang.Math.*;

/**
 * Learn the repeating electrical buzz in a noisy room before a note starts.
 * Both 50 and 60 Hz complete whole cycles in 100 ms. Require phase agreement
 * across windows and an overtone; a clean low note alone is not interference.
 */
final class MainsFilter {
    private static final int SIZE=PitchTracker.RATE/10;
    private static final double[] SINE=new double[SIZE];
    static {
        for(int i=0;i<SIZE;i++)SINE[i]=sin(i*2*PI/SIZE);
    }
    private final double[] input=new double[SIZE],noise=new double[SIZE];
    private final double[] re=new double[3],im=new double[3];
    private double prevRe,prevIm,noisePower;
    private int pos,previous,active,misses;

    void reset(){pos=previous=active=misses=0;}

    void process(double[] block){
        double power=0;
        for(double v:block)power+=v*v;
        System.arraycopy(block,0,input,pos,block.length);
        if(active!=0){
            if(power<noisePower*block.length*.15)active=0;
            else for(int i=0;i<block.length;i++)block[i]-=noise[pos+i];
        }
        pos+=block.length;
        if(pos<SIZE)return;
        pos=0;
        learn();
    }

    private double project(int cycles,int h){
        double a=0,b=0;
        for(int i=0,k=0;i<SIZE;i++){
            a+=input[i]*SINE[k];
            b+=input[i]*SINE[(k+SIZE/4)%SIZE];
            k+=cycles;
            if(k>=SIZE)k-=SIZE;
        }
        re[h]=a*2/SIZE;im[h]=b*2/SIZE;
        return re[h]*re[h]+im[h]*im[h];
    }

    private void learn(){
        double energy=0;
        for(double v:input)energy+=v*v;
        energy*=2.0/SIZE;
        int line=0;
        if(++misses>8)active=0;
        if(energy>1e-8){
            for(int cycles=5;cycles<=6;cycles++){
                double root=project(cycles,0);
                if(root<.32*energy)continue;
                double second=project(2*cycles,1);
                if(second<.02*root||second>.55*root)continue;
                double third=project(3*cycles,2);
                if(energy-root-second-third<.02*energy)continue;
                line=cycles;
                double x=re[0]-prevRe,y=im[0]-prevIm;
                if(previous==line&&x*x+y*y<.12*root){
                    double blend=active==line?.25:1;
                    noisePower=0;
                    for(int i=0;i<SIZE;i++){
                        double hum=0;
                        for(int h=0;h<3;h++){
                            int k=(i*cycles*(h+1))%SIZE;
                            hum+=re[h]*SINE[k]+im[h]*SINE[(k+SIZE/4)%SIZE];
                        }
                        noise[i]+=blend*(hum-noise[i]);
                        noisePower+=noise[i]*noise[i];
                    }
                    noisePower/=SIZE;
                    active=line;misses=0;
                }
                prevRe=re[0];prevIm=im[0];
                break;
            }
        }
        // Stop subtracting if the room changed while a note was playing.
        // Otherwise the old model could itself create a phantom bass tone.
        if(active!=0&&line==0&&project(active,0)<noisePower*.2)active=0;
        previous=line;
    }
}
