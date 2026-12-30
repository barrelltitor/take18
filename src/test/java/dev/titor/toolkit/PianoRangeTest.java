package dev.titor.toolkit;

import java.util.Random;
import org.junit.Test;
import static java.lang.Math.*;
import static org.junit.Assert.*;

/** Isolated keystrokes, with short attacks, detuning, stretched partials and mic noise. */
public class PianoRangeTest {
    private final short[] pcm=new short[480];
    private final Random rng=new Random(371);
    private final PitchTracker tracker=new PitchTracker();
    private final int[] chromatic={};

    private double feed(int hop,double hz,boolean piano,PitchTracker.Target target){
        for(int i=0;i<pcm.length;i++){
            double t=(hop*480+i)/48000.0;
            double phase=2*PI*hz*t;
            double x=sin(phase);
            if(piano){
                double stretch=min(.009,.00045*pow(hz/660,1.8));
                x+=.49*exp(-5*t)*sin(2*phase*sqrt(1+3*stretch));
                x+=.18*exp(-9*t)*sin(3*phase*sqrt(1+8*stretch));
                x+=.20*sin(phase*1.00085);
                x*=min(1,t/.004)*exp(-t*(3+hz*.0017));
                x+=.043*rng.nextGaussian()+.022*sin(120*PI*t);
            }
            pcm[i]=(short)(x*5100);
        }
        return tracker.push(pcm,pcm.length,target);
    }

    @Test public void chromaticAndLockedHighNotes(){
        int hits=0,all=0;
        double worst=0;
        for(int reference:new int[]{420,440,460})for(int key=76;key<=112;key++){
            for(int lock:new int[]{-1,key}){
                PitchTracker.Target target=new PitchTracker.Target(reference,lock,chromatic);
                double expected=key+((key%3)-1)*.19;
                double hz=Signal.hz(expected,reference);
                for(int hop=0;hop<18;hop++){
                    double got=feed(hop,hz,false,target);
                    if(hop<7)continue;
                    double cents=abs(Signal.note(got,reference)-expected)*100;
                    if(cents<2)hits++;
                    worst=max(worst,cents);
                    all++;
                }
            }
        }
        System.out.println("E5–E8 pure, within 2 cents: "+hits+"/"+all+" worst "+worst);
        assertEquals(all,hits);
    }

    @Test public void highPianoAttackWithRoomNoise(){
        int good=0,total=0,wrong=0,latest=0;
        for(int note=76;note<=112;note++){
            PitchTracker.Target target=new PitchTracker.Target(440,-1,chromatic);
            double hz=Signal.hz(note+.11,440);
            int first=500;
            for(int hop=0;hop<25;hop++){
                double result=feed(hop,hz,true,target);
                double cents=1200*abs(log(result/hz)/log(2));
                if(cents<5)first=min(first,(hop+1)*10);
                if(hop<8||hop>=20)continue;
                if(cents<5)good++;
                if(result>0&&cents>45)wrong++;
                total++;
            }
            latest=max(latest,first);
        }
        System.out.println("E5–E8 struck, within 5 cents: "+good+"/"+total+" wrong "+wrong+" latest "+latest+" ms");
        assertTrue(good>=total*.98);assertEquals(0,wrong);assertTrue(latest<=100);
    }

    @Test public void outOfBandPartialsDoNotFoldIntoTheTuner(){
        for(double hz:new double[]{6800,7900,9260,11100,14900,18100,22100}){
            PitchTracker.Target target=new PitchTracker.Target(440,-1,chromatic);
            for(int hop=0;hop<26;hop++){
                double result=feed(hop,hz,false,target);
                if(hop>=10)assertEquals("folded from "+hz,0,result,0);
            }
        }
    }

    @Test public void shortPianoNotesLockBeforeTheTailDisappears(){
        for(int key:new int[]{93,96,101,105,108,112}){
            double hz=Signal.hz(key,440);
            PitchTracker.Target target=new PitchTracker.Target(440,-1,chromatic);
            int correct=0;
            for(int hop=-20;hop<12;hop++){
                for(int i=0;i<pcm.length;i++){
                    double t=(hop*pcm.length+i)/48000.0;
                    double tone=t<=0?0:6000*min(1,t/.002)*exp(-45*t)*sin(2*PI*hz*t);
                    pcm[i]=(short)(tone+100*rng.nextGaussian()+65*sin(100*PI*t));
                }
                double got=tracker.push(pcm,pcm.length,target);
                if(hop<0||got<=0)continue;
                if(abs(Signal.note(got,440)-key)<.08)correct++;
            }
            assertTrue("Short note "+key+" had "+correct+" correct readings",correct>=4);
        }
    }

    @Test public void fullKeyboardWorksWhenAlternatingWithGuitar(){
        for(int key:new int[]{21,40,48,69,76,108,40,112,21}){
            int[] strings=key==40?new int[]{40,45,50,55,59,64}:chromatic;
            PitchTracker.Target target=new PitchTracker.Target(440,-1,strings);
            double hz=Signal.hz(key,440);
            for(int hop=0;hop<38;hop++){
                double got=feed(hop,hz,false,target);
                if(hop>25)assertEquals("Key "+key,key,Signal.note(got,440),.04);
            }
        }
    }
}
