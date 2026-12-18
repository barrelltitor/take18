package dev.titor.toolkit;

import java.io.*;
import static dev.titor.toolkit.Signal.RATE;

final class Calibration {
    static final int FIRST=RATE/2, PERIOD=RATE, LENGTH=960, END=RATE*4;
    private static final short[] sweep=new short[LENGTH];
    static {
        for(int i=0;i<LENGTH;i++){
            double t=i/(double)RATE;
            sweep[i]=(short)(9500*Math.sin(Math.PI*i/LENGTH)*Math.sin(2*Math.PI*t*(600+60000*t)));
        }
    }
    static short sample(long frame){
        long n=frame-FIRST;
        return n>=0&&n<3L*PERIOD&&n%PERIOD<LENGTH?sweep[(int)(n%PERIOD)]:0;
    }
    static int measure(File file)throws IOException{
        int size=(int)Math.min(file.length()/2,END+RATE);
        byte[] raw=new byte[size*2];
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){in.readFully(raw);}
        short[] pcm=new short[size];
        for(int i=0;i<size;i++)pcm[i]=(short)((raw[2*i]&255)|(raw[2*i+1]<<8));
        return measure(pcm);
    }
    static int measure(short[] pcm)throws IOException{
        int[] offsets=new int[3];
        double energy=0;
        for(short v:sweep)energy+=(double)v*v;
        for(int k=0;k<3;k++){
            int expected=FIRST+k*PERIOD,best=0;
            double top=0;
            int end=Math.min(pcm.length-LENGTH,expected+RATE*4/5);
            for(int i=expected-RATE/10;i<=end;i++){
                double sum=0,power=0;
                for(int j=0;j<LENGTH;j+=4){
                    int v=pcm[i+j];
                    sum+=(double)v*sweep[j];power+=(double)v*v;
                }
                if(power<240*30*30)continue;
                double score=Math.abs(sum)/Math.sqrt(power*energy/4);
                if(score>top){top=score;best=i;}
            }
            if(top<.42)throw new IOException("Could not hear all three tones. Move the earpiece closer to the mic.");
            offsets[k]=expected-best;
        }
        java.util.Arrays.sort(offsets);
        if(offsets[2]-offsets[0]>RATE/100)throw new IOException("Timing varied too much. Retry in a quiet room.");
        return Math.round(offsets[1]/48f);
    }
}
