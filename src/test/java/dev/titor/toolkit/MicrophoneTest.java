package dev.titor.toolkit;

import java.util.Arrays;
import java.util.Random;
import org.junit.Test;
import static java.lang.Math.*;
import static org.junit.Assert.*;

/** Replay microphone-sized PCM through the same streaming detector as Engine. */
public class MicrophoneTest {
    private static final int[] GUITAR={40,45,50,55,59,64};
    private final short[] block=new short[Signal.RATE/100];
    private final PitchTracker tracker=new PitchTracker();
    private final Random random=new Random(943);
    private final PitchTracker.Target guitar=new PitchTracker.Target(440,-1,GUITAR);

    private void tone(int hop,double hz,double root,double second,double third){
        for(int i=0;i<block.length;i++){
            double p=2*PI*hz*(hop*block.length+i)/Signal.RATE;
            block[i]=(short)(6000*(root*sin(p)+second*sin(2*p)+third*sin(3*p)));
        }
    }

    @Test public void chromaticRangeAndSilence(){
        for(int ref:new int[]{420,440,460})for(int note=23;note<=89;note++){
            PitchTracker.Target target=new PitchTracker.Target(ref,-1,new int[0]);
            double hz=Signal.hz(note+.08,ref);
            for(int hop=0;hop<22;hop++){
                tone(hop,hz,.6,.22,.14);
                double got=tracker.push(block,block.length,target);
                if(hop>=16)assertEquals("note "+note,note+.08,Signal.note(got,ref),.035);
            }
        }
        Arrays.fill(block,(short)0);
        for(int j=0;j<20;j++)assertEquals(0,tracker.push(block,block.length,guitar),0);
    }

    @Test public void lockedStringNeedsEvidenceOfItsFundamental(){
        for(int midi:GUITAR)for(int multiple:new int[]{2,3}){
            PitchTracker.Target lock=new PitchTracker.Target(440,midi,GUITAR);
            for(int hop=0;hop<40;hop++){
                tone(hop,Signal.hz(midi,440)*multiple,1,0,0);
                assertEquals("harmonic "+multiple+" of "+midi,0,tracker.push(block,block.length,lock),0);
            }
            // Two different partials of the same string still imply its missing root.
            for(int hop=0;hop<30;hop++){
                tone(hop,Signal.hz(midi,440),0,1,.45);
                double hz=tracker.push(block,block.length,lock);
                if(hop>=16)assertEquals(midi,Signal.note(hz,440),.03);
            }
        }
    }

    @Test public void partialReadsPreservePitchAndStrobePhase(){
        PitchTracker split=new PitchTracker();
        for(int hop=0;hop<80;hop++){
            tone(hop,hop<38?82.6:196.7,.3,1,.5);
            double expected=tracker.push(block,block.length,guitar),got=0;
            for(int pos=0;pos<block.length;){
                int end=min(block.length,pos+1+random.nextInt(151));
                got=split.push(Arrays.copyOfRange(block,pos,end),end-pos,guitar);
                pos=end;
            }
            assertEquals(expected,got,0);
            assertEquals(tracker.phase,split.phase,0);
        }
        assertEquals(196.7,split.push(block,3,guitar),.2);
        assertEquals(0,split.push(block,1,new PitchTracker.Target(440,40,GUITAR)),0);
    }

    @Test public void changesStringWithoutWaitingForSilence(){
        int hop=0;
        for(int midi:new int[]{40,59,45,55,50,64,40}){
            for(int i=0;i<26;i++){
                tone(hop++,Signal.hz(midi+.1,440),1,.6,.3);
                double got=tracker.push(block,block.length,guitar);
                if(i>=8)assertEquals("string "+midi+" at "+i,midi+.1,Signal.note(got,440),.15);
            }
        }
    }

    @Test public void decayingGuitarAfterNoisyRoom(){
        for(int hum:new int[]{50,60})for(int midi:GUITAR){
            PitchTracker.Target target=new PitchTracker.Target(440,-1,GUITAR);
            double hz=Signal.hz(midi-.14,440);
            int good=0;
            for(int hop=0;hop<150;hop++){
                for(int i=0;i<block.length;i++){
                    double t=(hop*block.length+i)/(double)Signal.RATE;
                    double angle=2*PI*hz*(t-.6);
                    double room=1000*sin(2*PI*hum*t)+360*random.nextGaussian();
                    double pluck=t<.6?0:3800*exp(-2*(t-.6))*(.5*sin(angle)+sin(2*angle)+.4*sin(3*angle));
                    block[i]=(short)(room+pluck);
                }
                double got=tracker.push(block,block.length,target);
                if(hop<60)assertEquals("ambient "+hum,0,got,0);
                if(hop>=75&&abs(Signal.note(got,440)-midi+.14)<.05)good++;
            }
            assertTrue(midi+" over "+hum+" Hz mains, "+good+"/75",good>=68);
        }
    }

    @Test public void stableHumInBassModeClearsAndReleasesForAPluck(){
        for(int hum:new int[]{50,60}){
            int[] bass={23,28,33,38,43};
            PitchTracker.Target target=new PitchTracker.Target(440,-1,bass);
            double f=Signal.hz(28+.15,440);
            int good=0;
            for(int hop=0;hop<160;hop++){
                for(int i=0;i<block.length;i++){
                    double t=(hop*block.length+i)/(double)Signal.RATE;
                    double a=2*PI*hum*t,s=2*PI*f*t;
                    double room=1200*(sin(a)+.38*sin(2*a)+.17*sin(3*a)+.6*random.nextGaussian());
                    double bassNote=2800*(.4*sin(s)+sin(2*s)+.6*sin(3*s)+.32*sin(4*s));
                    block[i]=(short)(hop>=135?0:room+(hop<60?0:bassNote));
                }
                double got=tracker.push(block,block.length,target);
                if(hop>=40&&hop<60||hop>=155)assertEquals("hum "+hum,0,got,0);
                if(hop>=75&&hop<135&&abs(Signal.note(got,440)-28.15)<.05)good++;
            }
            assertTrue("bass over "+hum+" Hz mains "+good+"/60",good>=55);
        }
    }

    @Test public void fadingOddPartialsDoNotCauseAFleetingOctaveJump(){
        // Briefly lose the odd harmonics of a flat G3. Then really move to G4.
        double hz=193;
        for(int hop=0;hop<105;hop++){
            boolean evenOnly=(hop>=28&&hop<33)||hop>=67;
            tone(hop,hz,evenOnly?0:.19,1,evenOnly?0:.21);
            double got=tracker.push(block,block.length,guitar);
            if(hop>=18&&hop<67)assertEquals("held at "+hop,hz,got,3);
            if(hop>=80)assertEquals("new octave at "+hop,hz*2,got,4);
        }
    }

    @Test public void nearbyFanToneDoesNotPullDownTunedStringsOffPitch(){
        PitchTracker.Target dropD=new PitchTracker.Target(440,-1,new int[]{38,45,50,55,59,64});
        for(double f:new double[]{73.42,82.4,98.1,110.8}){
            int accurate=0;
            for(int hop=0;hop<110;hop++){
                for(int i=0;i<block.length;i++){
                    double t=(hop*block.length+i)/(double)Signal.RATE;
                    double x=2*PI*f*t;
                    double note=.56*sin(x)+.53*sin(2*x)+.4*sin(3*x)+.29*sin(4*x);
                    block[i]=(short)(6000*(note+.12*sin(2*PI*(f+3.2)*t)));
                }
                double got=tracker.push(block,block.length,dropD);
                if(hop>=20&&abs(1200*log(got/f)/log(2))<=5)accurate++;
            }
            assertTrue(f+" Hz with interference, "+accurate+"/90",accurate>=85);
        }
    }

    @Test public void stableLowNotesAreNotNotchedOut(){
        for(double f:new double[]{49,50,58.27,60,61.74}){
            PitchTracker.Target chromatic=new PitchTracker.Target(440,-1,new int[0]);
            for(int hop=0;hop<65;hop++){
                tone(hop,f,1,.41,.18);
                double got=tracker.push(block,block.length,chromatic);
                if(hop>=20)assertEquals(f,got,f*.002);
            }
        }
    }

    @Test public void unrelatedBassHumDoesNotPullBDownAnOctave(){
        PitchTracker.Target target=new PitchTracker.Target(440,-1,new int[0]);
        double f=Signal.hz(47,440);
        for(int hop=0;hop<70;hop++){
            tone(hop,f,1,.7,.25);
            for(int i=0;i<block.length;i++){
                double t=(hop*block.length+i)/(double)Signal.RATE;
                block[i]+=(short)(1700*sin(2*PI*60*t)+400*random.nextGaussian());
            }
            double got=tracker.push(block,block.length,target);
            if(hop>=20)assertEquals(f,got,.42);
        }
    }
}
