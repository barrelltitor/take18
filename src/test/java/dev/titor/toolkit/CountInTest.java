package dev.titor.toolkit;

import org.junit.Test;
import static org.junit.Assert.*;

public class CountInTest {
    @Test public void leadUsesWholeBeatsAndHandsOffOnTheExactFirstDownbeat(){
        final int bpm=137,beats=3;
        int minute=60*Signal.RATE;
        for(int bars:new int[]{1,2,4})for(int division=1;division<=Signal.DIVISIONS.length;division++){
            Signal.Clock clock=new Signal.Clock(),single=new Signal.Clock();
            clock.countIn(bars,beats);
            int total=bars*beats;
            int first=(minute*total+bpm-1)/bpm;
            for(int i=0;i<first;i++){
                int sample=clock.tick(bpm,beats,division,0,0);
                assertEquals(.65*single.tick(bpm,beats,1,0,1),sample,1);
                int beat=i*bpm/minute;
                assertEquals(total-beat,clock.countdown());
                assertEquals(beat%beats,clock.beat());
                assertEquals(-1,clock.bar);
                assertFalse(clock.silent(1));
            }
            int until=(minute*(total+beats*2)+bpm-1)/bpm;
            for(int i=first;i<until;i++){
                int sample=clock.tick(bpm,beats,division,0,1);
                int played=i*bpm/minute-total;
                assertEquals(0,clock.countdown());
                assertEquals(played%beats,clock.beat());
                assertEquals(played>=beats,clock.silent(1));
                if(i==first+8)assertNotEquals(0,sample);
            }
        }
    }

    @Test public void everySubdivisionHasAnAudibleClickEvenAtMaximumTempo(){
        for(int divisions=1;divisions<=Signal.DIVISIONS.length;divisions++){
            Signal.Clock clock=new Signal.Clock();
            clock.countIn(0,4);
            int[] peaks=new int[divisions];
            for(int i=0;i<60*Signal.RATE/260;i++){
                int phase=i*260*divisions/(60*Signal.RATE);
                int value=clock.tick(260,4,divisions,0,1);
                peaks[phase]=Math.max(peaks[phase],Math.abs(value));
                assertEquals(0,clock.countdown());
            }
            for(int peak:peaks)assertTrue(peak>4000);
        }
    }

    @Test public void restartAndSeekNeverInheritAnUnfinishedCount(){
        Signal.Clock c=new Signal.Clock();
        c.countIn(2,7);
        c.tick(70,7,5,0,1);assertEquals(14,c.countdown());
        c.countIn(1,4);c.tick(160,4,6,0,1);assertEquals(4,c.countdown());
        c.align(0,new Signal.Monitor(120,4,3,0,1,75,0));
        c.tick(120,4,3,0,1);assertEquals(0,c.countdown());assertEquals(0,c.bar);
        c.countIn(1,4);c.reset();assertEquals(0,c.countdown());
    }
}
