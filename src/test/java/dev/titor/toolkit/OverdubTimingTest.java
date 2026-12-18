package dev.titor.toolkit;

import org.junit.Test;
import static dev.titor.toolkit.OverdubTiming.*;
import static org.junit.Assert.*;

public class OverdubTimingTest {
    private static final long ORIGIN=50_000_000_000L;
    private void report(OverdubTiming timing,int step,int delayMs){
        // The microphone and headphone timestamps refer to different frames.
        long now=ORIGIN+step*200_000_000L;
        timing.sample(step*9600L,now,step*9600L-4800,now-100_000_000L+delayMs*1_000_000L,now);
    }
    @Test public void headsetLatencyMovesTakeEarlierAndRejectsStartupOutlier(){
        OverdubTiming t=new OverdubTiming();
        int i=0;
        for(int delay:new int[]{10,182,179,181,180,180,180})report(t,++i,delay);
        assertEquals(-180,t.estimate());
        assertTrue(t.ready());
    }
    @Test public void positiveAndZeroOffsets(){
        for(int delay:new int[]{-15,0,45,270}){
            OverdubTiming t=new OverdubTiming();
            for(int i=1;i<=5;i++)report(t,i,delay);
            assertEquals(-delay,t.estimate());
        }
    }
    @Test public void missingStalledUnstableOrWrongClockDoesNotInventDelay(){
        OverdubTiming t=new OverdubTiming();
        assertEquals(UNKNOWN,t.estimate());
        for(int i=1;i<9;i++)report(t,1,80);
        t.sample(48000,ORIGIN,46000,ORIGIN,ORIGIN+60_000_000_000L);
        assertEquals(UNKNOWN,t.estimate());
        for(int i=2;i<=7;i++)report(t,i,50*i);
        assertEquals(UNKNOWN,t.estimate());
    }
    @Test public void changedRouteDiscardsMixedMeasurements(){
        OverdubTiming t=new OverdubTiming();t.route("wired");
        for(int i=1;i<=6;i++)report(t,i,60);
        assertEquals(-60,t.estimate());t.route("wireless");
        assertEquals(UNKNOWN,t.estimate());
    }
    @Test public void savedAdjustmentFollowsMeasuredLatencyAndHasFallback(){
        assertEquals(-180,aligned(-180,UNKNOWN,UNKNOWN));
        assertEquals(-205,aligned(-180,-125,-100));
        assertEquals(-125,aligned(UNKNOWN,-125,-100));
        assertEquals(-125,aligned(-180,-125,UNKNOWN));
        assertEquals(0,aligned(UNKNOWN,UNKNOWN,UNKNOWN));
    }
}
