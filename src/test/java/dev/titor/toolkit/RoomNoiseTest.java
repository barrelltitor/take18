package dev.titor.toolkit;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static java.lang.Math.*;
import static org.junit.Assert.*;

public class RoomNoiseTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private static final int RATE=Signal.RATE;
    private Timeline.Take take(int n,int seed,boolean signal)throws Exception{
        File file=temp.newFile();
        Random random=new Random(seed);
        short[] pcm=new short[n];
        for(int i=0;i<n;i++){
            double t=i/(double)RATE;
            double sample=175*random.nextGaussian()+120*sin(2*PI*60*t)+60*sin(2*PI*120*t);
            if(signal&&t>=.5&&t<1.5)sample+=4700*sin(2*PI*330*t)+1200*sin(2*PI*660*t);
            if(signal&&i==RATE/2)sample=22000;
            pcm[i]=(short)sample;
        }
        try(OutputStream out=new FileOutputStream(file)){Timeline.pcm(pcm,n,new byte[2*n],out);}
        Timeline.Take result=new Timeline.Take(file);result.gain=100;
        return result;
    }
    private short[] render(List<Timeline.Take> tracks)throws Exception{
        try(Timeline mix=new Timeline(tracks)){
            short[] samples=new short[(int)mix.end],block=new short[Timeline.BLOCK];
            for(int i=0;i<samples.length;i+=block.length){
                mix.read(i,block);
                System.arraycopy(block,0,samples,i,min(block.length,samples.length-i));
            }
            return samples;
        }
    }
    private double power(short[] data,int from,int end){
        double sum=0;
        for(int j=from;j<end;j++)sum+=(double)data[j]*data[j];
        return sum/(end-from);
    }
    private double db(double value){return 10*log10(value);}
    @Test public void lessNoiseBetweenNotesWithoutMovingOrClippingTheAttack()throws Exception{
        Timeline.Take t=take(2*RATE+113,74,true);
        List<Timeline.Take> tracks=Collections.singletonList(t);
        byte[] source=Files.readAllBytes(t.file.toPath());
        short[] dry=render(tracks);
        double previous=0;
        for(int i=1;i<=3;i++){
            t.noise=i;
            short[] wet=render(tracks);
            assertEquals(dry.length,wet.length);
            double noise=db(power(wet,1000,21000)/power(dry,1000,21000));
            double signal=db(power(wet,30000,65000)/power(dry,30000,65000));
            int peak=0;
            for(int j=0;j<wet.length;j++)if(abs(wet[j])>abs(wet[peak]))peak=j;
            System.out.printf(Locale.US,"%s noise %+.2f dB tone %+.3f dB attack offset %d samples%n",
                RoomNoise.LEVELS[i],noise,signal,peak-RATE/2);
            assertEquals(RATE/2,peak);assertTrue(wet[peak]>15500);
            assertTrue(abs(signal)<.20);assertTrue(noise<previous-1);
            previous=noise;
        }
        assertTrue(previous< -8);
        t.noise=0;
        assertArrayEquals(dry,render(tracks));
        assertArrayEquals(source,Files.readAllBytes(t.file.toPath()));
    }
    @Test public void independentOverdubsDoNotBuildUpTheSameNoise()throws Exception{
        List<Timeline.Take> layers=new ArrayList<>();
        for(int i=0;i<4;i++)layers.add(take(RATE,13+i,false));
        short[] dry=render(layers);
        for(Timeline.Take t:layers)t.noise=2;
        short[] clean=render(layers);
        double db=db(power(clean,1024,45000)/power(dry,1024,45000));
        System.out.printf(Locale.US,"Four layers: %+.2f dB of room noise%n",db);
        assertTrue(db< -6);
    }

    @Test public void ignoresTheGatedMicAtTheStartWhenLearningRoomNoise()throws Exception{
        Timeline.Take t=take(3*RATE,121,false);
        try(RandomAccessFile out=new RandomAccessFile(t.file,"rw")){
            Random random=new Random(13);
            for(int i=0;i<1.2*RATE;i++){
                short v=(short)(random.nextInt(13)-6);
                out.write(v);out.write(v>>8);
            }
        }
        short[] dry=render(Collections.singletonList(t));
        t.noise=2;
        short[] wet=render(Collections.singletonList(t));
        double result=db(power(wet,2*RATE,3*RATE)/power(dry,2*RATE,3*RATE));
        System.out.printf(Locale.US,"After gated input %+.2f dB%n",result);
        assertTrue(result< -7);
        assertTrue(power(wet,1000,RATE)<20);
    }
    @Test public void sustainedBassNotesSurviveStrongReduction()throws Exception{
        for(double hz:new double[]{41.2,49,58.27,61.74,82.4,110,440}){
            File source=temp.newFile();
            short[] pcm=new short[Signal.RATE];
            for(int i=0;i<pcm.length;i++){
                double phase=2*PI*i*hz/RATE;
                double level=hz==49||hz==61.74?370:2400;
                pcm[i]=(short)(level*(sin(phase)+.30*sin(2*phase)));
            }
            try(OutputStream out=new FileOutputStream(source)){Timeline.pcm(pcm,pcm.length,new byte[2*pcm.length],out);}
            Timeline.Take t=new Timeline.Take(source);t.gain=100;t.noise=3;
            short[] wet=render(Collections.singletonList(t));
            double change=db(power(wet,1000,46000)/power(pcm,1000,46000));
            assertTrue(hz+" changed by "+change+" dB",abs(change)<.35);
        }
    }

    @Test public void capturesWithAPhaseBreakStillSuppressMainsHum()throws Exception{
        for(int hz:new int[]{50,60}){
            File source=temp.newFile();
            short[] pcm=new short[5*RATE];
            Random random=new Random(hz);
            for(int i=RATE;i<pcm.length;i++){
                double p=2*PI*i*hz/RATE+(i<3*RATE?0:2.4);
                pcm[i]=(short)(320*sin(p)+120*sin(2*p)+200*random.nextGaussian());
            }
            try(OutputStream out=new FileOutputStream(source)){Timeline.pcm(pcm,pcm.length,new byte[2*pcm.length],out);}
            Timeline.Take t=new Timeline.Take(source);t.gain=100;t.noise=2;
            short[] wet=render(Collections.singletonList(t));
            double change=db(power(wet,RATE,pcm.length)/power(pcm,RATE,pcm.length));
            assertTrue(hz+" Hz hum changed by "+change+" dB",change< -8);
        }
    }

    @Test public void reducesFanAndHissUnderAQuietPluckWithoutTruncatingItsTail()throws Exception{
        File file=temp.newFile();
        Random random=new Random(219);
        short[] noisy=new short[3*RATE],clean=new short[noisy.length];
        double fan=0;
        for(int i=0;i<noisy.length;i++){
            double t=i/(double)RATE;
            // A band of low-frequency air noise, mic hiss and a drifting fan.
            fan=.945*fan+46*random.nextGaussian();
            double noise=fan+120*random.nextGaussian()+85*sin(2*PI*79*t+.3*sin(7*t));
            double u=t-.45;
            if(u>0&&u<2){
                double phase=2*PI*146.83*u;
                double note=sin(phase)+.36*sin(phase*2.0007)+.23*sin(phase*3.003);
                clean[i]=(short)(3000*note*min(1,u/.005)*exp(-.9*u));
            }
            noisy[i]=(short)(clean[i]+noise);
        }
        try(OutputStream out=new FileOutputStream(file)){Timeline.pcm(noisy,noisy.length,new byte[2*noisy.length],out);}
        Timeline.Take t=new Timeline.Take(file);t.gain=100;t.noise=2;
        short[] wet=render(Collections.singletonList(t));
        double dryError=0,wetError=0,tail=0,actual=0;
        for(int i=RATE/2;i<2.4*RATE;i++){
            dryError+=pow(noisy[i]-clean[i],2);
            wetError+=pow(wet[i]-clean[i],2);
            if(i>=2*RATE){
                tail+=(double)clean[i]*clean[i];
                actual+=(double)clean[i]*wet[i];
            }
        }
        double residual=db(wetError/dryError),change=2*db(actual/tail);
        System.out.printf(Locale.US,"Fan and hiss under a pluck %+.2f dB, tail %+.2f dB%n",residual,change);
        assertTrue(residual<-2);
        assertTrue(abs(change)<.7);
    }
    @Test public void randomSeeksLoopAndOffsetUseTheSameSamples()throws Exception{
        Timeline.Take t=take(2*RATE+301,64,true);t.noise=2;
        List<Timeline.Take> tracks=Collections.singletonList(t);
        short[] reference=render(tracks);
        try(Timeline mix=new Timeline(tracks,true)){
            short[] out=new short[Timeline.BLOCK];
            for(int offset:new int[]{0,23,-91,0}){
                t.offset=offset;
                mix.readLive(22000,out); // allow the sync crossfade to finish
                for(int pos:new int[]{30001,95920,6000,95001,6000,6001,0,18033,0}){
                    mix.readLive(pos,out);
                    for(int i=0;i<out.length;i++){
                        int at=pos+i-offset*48;
                        assertEquals(at<0||at>=reference.length?0:reference[at],out[i]);
                    }
                }
            }
        }
    }
    @Test public void tinyTakeAndLiveEffectChangesAreSafe()throws Exception{
        Timeline.Take tiny=take(3,10,false);
        short[] raw=render(Collections.singletonList(tiny));
        tiny.noise=3;
        assertArrayEquals(raw,render(Collections.singletonList(tiny)));
        Timeline.Take t=take(RATE,9,true);
        List<Timeline.Take> tracks=Collections.singletonList(t);
        short[] dry=render(tracks);
        try(Timeline live=new Timeline(tracks,true);Timeline fixed=new Timeline(tracks)){
            short[] out=new short[Timeline.BLOCK];
            for(int strength:new int[]{1,3,2,0}){
                t.noise=strength;
                short[] reference=render(tracks);
                live.readLive(10000,out);
                for(int i=192;i<out.length;i++)assertEquals(reference[10000+i],out[i]);
                fixed.read(10000,out);
                assertArrayEquals(Arrays.copyOfRange(dry,10000,10000+out.length),out);
            }
        }
    }
}
