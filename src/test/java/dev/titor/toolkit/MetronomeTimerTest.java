package dev.titor.toolkit;

import java.util.Arrays;
import org.junit.Test;
import static dev.titor.toolkit.Signal.RATE;
import static dev.titor.toolkit.Timeline.BLOCK;
import static org.junit.Assert.*;

public class MetronomeTimerTest {
    private long millis;
    private final MetronomeTimer timer=new MetronomeTimer(()->millis);

    @Test public void resumeKeepsFractionalSecondsAndDoesNotChargeForTimeAway(){
        timer.set(10,0);
        Signal.Clock pulse=timer.start(new Signal.Clock());
        long first=2L*RATE+137;
        timer.pause(first,pulse);
        assertTrue(timer.paused());
        millis+=86400000;
        assertEquals(8,timer.secondsLeft(first));
        assertEquals(10L*RATE-first,timer.framesLeft(0));
        assertSame(pulse,timer.start(new Signal.Clock()));
        assertFalse(timer.paused());
        long second=3L*RATE+239;
        timer.pause(second,pulse);
        millis+=86400000;
        timer.start(new Signal.Clock());
        long remaining=10L*RATE-first-second;
        assertEquals(remaining,timer.framesLeft(0));
        assertEquals(1,timer.framesLeft(remaining-1));
        assertEquals(0,timer.framesLeft(remaining));
        // Expiration, unlike pause, starts the next session at the full setting.
        Signal.Clock fresh=new Signal.Clock();
        assertSame(fresh,timer.start(fresh));
        assertEquals(10,timer.secondsLeft(0));
    }

    @Test public void pausingDuringCountInAndQuietBarsKeepsTheSameSampleGrid(){
        timer.set(8,0);
        Signal.Clock control=new Signal.Clock(),pulse=timer.start(new Signal.Clock());
        control.countIn(1,2);pulse.countIn(1,2);
        int frame=0;
        for(int i=0;i<4*RATE;i++){
            if(i==RATE/3||i==2*RATE+315){
                if(i<RATE)assertTrue(pulse.countdown()>0);
                else assertTrue(pulse.silent(1));
                timer.pause(frame,pulse);
                millis+=60000;
                pulse=timer.start(new Signal.Clock());
                frame=0;
            }
            assertEquals(control.tick(120,2,3,1,1),pulse.tick(120,2,3,1,1));
            assertEquals(control.countdown(),pulse.countdown());
            assertEquals(control.silent(1),pulse.silent(1));
            frame++;
        }
        assertEquals(4L*RATE,timer.framesLeft(frame));
    }

    @Test public void pauseAfterAnAudioStallKeepsTheShorterWallTimeLimit(){
        timer.set(10,0);
        Signal.Clock pulse=timer.start(new Signal.Clock());
        millis=6500;
        timer.pause(3L*RATE,pulse);
        millis+=30000;
        timer.start(new Signal.Clock());
        assertEquals(3500L*RATE/1000,timer.framesLeft(0));
        millis+=3500;
        assertEquals(0,timer.framesLeft(RATE));
        timer.pause(RATE,pulse);
        assertFalse(timer.paused());
    }

    @Test public void resetEditingAndOffDiscardTheSavedBeat(){
        Signal.Clock old=new Signal.Clock(),fresh=new Signal.Clock();
        timer.set(10,0);
        timer.pause(3L*RATE,old);
        timer.restart();
        assertFalse(timer.paused());
        assertSame(fresh,timer.start(fresh));
        assertEquals(10,timer.secondsLeft(0));
        timer.pause(3L*RATE,old);
        timer.set(20,0);
        assertFalse(timer.paused());
        assertSame(fresh,timer.start(fresh));
        assertEquals(20,timer.secondsLeft(0));
        timer.pause(3L*RATE,old);
        timer.set(0,0);
        timer.pause(5L*RATE,old);
        assertFalse(timer.paused());
        assertEquals(Long.MAX_VALUE,timer.framesLeft(0));
    }

    @Test public void offByDefaultAndCancellingLeavesTheMetronomeRunning(){
        timer.restart();
        assertEquals(0,timer.duration());
        assertTrue(timer.framesLeft(24L*3600*RATE)>BLOCK);
        timer.set(10,0);
        timer.set(0,9L*RATE);
        assertEquals(0,timer.secondsLeft(9L*RATE));
        assertTrue(timer.framesLeft(11L*RATE)>BLOCK);
        timer.restart();
        assertTrue(timer.framesLeft(10L*RATE)>BLOCK);
    }

    @Test public void roundsUpTheDisplayAndStopsExactlyAtTheLastFrame(){
        timer.set(65,0);
        assertEquals(65,timer.secondsLeft(RATE-1));
        assertEquals(64,timer.secondsLeft(RATE));
        assertEquals(1,timer.secondsLeft(65L*RATE-1));
        assertEquals(1,timer.framesLeft(65L*RATE-1));
        assertEquals(0,timer.framesLeft(65L*RATE));
        assertEquals(0,timer.framesLeft(65L*RATE+BLOCK));
        assertEquals(0,timer.secondsLeft(65L*RATE));
    }

    @Test public void settingDuringPlaybackStartsNowAndRestartUsesTheFullDuration(){
        long start=70L*RATE+71;
        timer.set(120,0);
        timer.set(5,start);
        assertEquals(5L*RATE,timer.framesLeft(start));
        assertEquals(0,timer.framesLeft(start+5L*RATE));
        timer.restart();
        assertEquals(5,timer.secondsLeft(0));
        assertEquals(0,timer.framesLeft(5L*RATE));
        timer.set(MetronomeTimer.MAX_SECONDS,3_000_000_000L);
        assertEquals((long)MetronomeTimer.MAX_SECONDS*RATE,timer.framesLeft(3_000_000_000L));
    }

    @Test public void aStallDoesNotExtendPlaybackOrReduceTheNextRun(){
        timer.set(8,0);
        millis=15423;
        timer.restart();
        millis+=7997;
        assertEquals(1,timer.secondsLeft(6L*RATE));
        assertEquals(144,timer.framesLeft(6L*RATE));
        millis+=3;
        assertEquals(0,timer.framesLeft(6L*RATE));
        millis+=700;
        assertEquals(0,timer.framesLeft(7L*RATE));
        timer.restart();
        assertEquals(8L*RATE,timer.framesLeft(0));
    }

    @Test public void countInTempoChangesAndSilentBarsAllConsumeTheSameTime(){
        timer.set(4,0);
        Signal.Clock pulse=new Signal.Clock();
        pulse.countIn(1,2);
        boolean counted=false,silent=false;
        long frame=0;
        while(frame<5L*RATE){
            int frames=(int)Math.min(BLOCK,timer.framesLeft(frame));
            if(frames==0)break;
            int bpm=frame<RATE?120:180;
            for(int i=0;i<frames;i++)pulse.tick(bpm,2,frame<2L*RATE?1:4,0,1);
            counted|=pulse.countdown()>0;
            silent|=pulse.silent(1);
            frame+=frames;
        }
        assertTrue(counted&&silent);
        assertEquals(4L*RATE,frame);
    }

    @Test public void softStopOnlyFadesTheLastFiveMillisecondsInBothChannels(){
        short[] stereo=new short[BLOCK*2];
        Arrays.fill(stereo,(short)12000);
        MetronomeTimer.fade(stereo,BLOCK,Long.MAX_VALUE);
        for(short sample:stereo)assertEquals(12000,sample);
        int split=RATE/400;
        MetronomeTimer.fade(stereo,BLOCK,BLOCK+split);
        assertEquals(12000,stereo[0]);
        assertEquals(6000,stereo[stereo.length-1]);
        Arrays.fill(stereo,(short)-12000);
        MetronomeTimer.fade(stereo,split,split);
        assertEquals(-5950,stereo[0]);
        assertEquals(0,stereo[split*2-2]);
        assertEquals(0,stereo[split*2-1]);
        assertEquals(-12000,stereo[split*2]);
    }

    @Test public void customTimeAcceptsSingleFieldsAndRejectsBadInput(){
        assertEquals(0,MetronomeTimer.parse("",""));
        assertEquals(5,MetronomeTimer.parse("","05"));
        assertEquals(90,MetronomeTimer.parse("1","30"));
        assertEquals(300,MetronomeTimer.parse("5",""));
        assertEquals(MetronomeTimer.MAX_SECONDS,MetronomeTimer.parse("999","59"));
        for(String invalid:new String[]{"-1","1000","3.5","999999999999"})
            assertEquals(-1,MetronomeTimer.parse(invalid,"0"));
        assertEquals(-1,MetronomeTimer.parse("0","60"));
        assertEquals(-1,MetronomeTimer.parse("1","-1"));
        assertEquals("0:05",MetronomeTimer.time(5));
        assertEquals("59:59",MetronomeTimer.time(3599));
        assertEquals("1:00:00",MetronomeTimer.time(3600));
        assertEquals("16:39:59",MetronomeTimer.time(MetronomeTimer.MAX_SECONDS));
    }
}
