package dev.titor.toolkit;

import java.util.Random;
import java.io.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class TrackerTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    static final int[] guitar={40,45,50,55,59,64};
    static final class Feed {
        final PitchTracker tracker=new PitchTracker();
        final short[] chunk=new short[480];
        final Random rng=new Random(18);
        int frame,first;
        double run(double hz,double second,double noise,int lock,int[] tuning,int hops){
            PitchTracker.Target t=new PitchTracker.Target(440,lock,tuning);
            double result=0;
            for(int i=1;i<=hops;i++){
                for(int j=0;j<480;j++){
                    double a=2*Math.PI*hz*frame++/48000;
                    chunk[j]=(short)(1600*(Math.sin(a)+second*Math.sin(2*a)+noise*2*rng.nextGaussian()));
                }
                result=tracker.push(chunk,480,t);
                if(result>0&&first==0)first=i*10;
            }
            System.out.printf("input %.3f second %.1f noise %.2f got %.3f first %d ms%n",hz,second,noise,result,first);
            return result;
        }
    }
    @Test public void notes(){
        for(int n:new int[]{23,28,33,38,40,45,50,55,59,64,69,76,89}){
            double f=Signal.hz(n,440);
            Feed feed=new Feed();
            assertEquals(n,Signal.note(feed.run(f,.25,0,-1,new int[0],26),440),.02);
            assertTrue(feed.first<=100);
        }
    }
    @Test public void lowE(){
        for(int[] strings:new int[][]{guitar,new int[0]}){
            for(double h:new double[]{0,4})for(double noise:new double[]{0,.35}){
                Feed feed=new Feed();
                assertEquals(82.407,feed.run(82.407,h,noise,-1,strings,35),.25);
                assertTrue(feed.first<=90);
            }
        }
    }
    @Test public void lock(){
        assertEquals(0,new Feed().run(110,0,0,40,guitar,25),0);
        assertEquals(83,new Feed().run(83,4,0,40,guitar,25),.1);
        assertEquals(0,new Feed().run(0,0,1,-1,guitar,25),0);
    }
    @Test public void phase(){
        for(double f:new double[]{439,441}){
            Feed a=new Feed(),b=new Feed();
            a.run(f,0,0,-1,new int[0],20);b.run(f,0,0,-1,new int[0],30);
            assertEquals((f-440)*.1,Math.IEEEremainder(b.tracker.phase-a.tracker.phase,1),.002);
        }
    }
    @Test public void decayingPlucks(){
        for(int midi:guitar){
            PitchTracker p=new PitchTracker();
            PitchTracker.Target t=new PitchTracker.Target(442,-1,guitar);
            short[] block=new short[480];
            double freq=Signal.hz(midi+.13,442),hz=0;
            for(int hop=0;hop<90;hop++){
                for(int i=0;i<480;i++){
                    double seconds=(hop*480+i)/48000.0,a=2*Math.PI*freq*seconds;
                    block[i]=(short)(3500*Math.exp(-2*seconds)*(Math.sin(a)+2.5*Math.sin(2*a)+.3*Math.sin(3*a)));
                }
                hz=p.push(block,480,t);
                if(hop>=16)assertEquals("String "+midi,midi+.13,Signal.note(hz,442),.025);
            }
            java.util.Arrays.fill(block,(short)0);
            for(int i=0;i<20;i++)hz=p.push(block,480,t);
            assertEquals(0,hz,0);
        }
    }
    private void checkStrings(String mode,int required){
        int good=0;
        for(int midi:guitar){
            Random rng=new Random(42);
            PitchTracker p=new PitchTracker();
            PitchTracker.Target t=new PitchTracker.Target(440,-1,guitar);
            short[] block=new short[480];
            double freq=Signal.hz(midi+.053,440);
            for(int hop=0;hop<52;hop++){
                for(int i=0;i<480;i++){
                    double seconds=(hop*480+i)/48000.0,a=2*Math.PI*freq*seconds;
                    double x=Math.sin(a);
                    switch(mode){
                        case "hum": x+=.65*Math.sin(100*Math.PI*seconds);break;
                        case "noise": x+=1.3*rng.nextGaussian();break;
                        case "missing": x=Math.sin(2*a)+.55*Math.sin(3*a);break;
                        case "stiff":
                            for(int h=2;h<=8;h++)x+=1.8/h*Math.sin(a*h*Math.sqrt(1+.00045*(h*h-1)));
                            break;
                        default: throw new AssertionError(mode);
                    }
                    block[i]=(short)(3000*x);
                }
                double hz=p.push(block,block.length,t);
                if(hop<12)continue;
                double cents=1200*Math.log(hz/freq)/Math.log(2);
                if(Math.abs(cents)<3)good++;
                assertTrue(mode+" note "+midi+" at "+hop+" error "+cents,Math.abs(cents)<12);
            }
        }
        assertTrue(mode+": "+good+" of 240 within 3 cents",good>=required);
    }
    @Test public void mainsHum(){checkStrings("hum",240);}
    @Test public void broadbandNoise(){checkStrings("noise",228);}
    @Test public void missingFundamental(){checkStrings("missing",240);}
    @Test public void stiffStrings(){checkStrings("stiff",240);}
    @Test public void seek()throws Exception{
        File file=temp.newFile();
        try(FileOutputStream out=new FileOutputStream(file)){
            for(int i=0;i<96000;i++){out.write(i);out.write(i>>8);}
        }
        Timeline.Take t=new Timeline.Take(file);t.gain=100;
        try(Timeline mix=new Timeline(java.util.Collections.singletonList(t))){
            short[] block=new short[Timeline.BLOCK*2];
            for(int pos:new int[]{0,480,75000,480,10,0,95999,1234}){
                assertEquals(Math.min(Timeline.BLOCK,96000-pos),mix.playbackFrames(pos,block));
                assertEquals(Timeline.limit((short)pos),block[0]);
            }
        }
    }
}
