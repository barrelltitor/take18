package dev.titor.toolkit;

import java.util.Locale;
import java.util.function.LongSupplier;
import static dev.titor.toolkit.Signal.RATE;

/** Counts metronome audio, including the count-in and silent bars. */
final class MetronomeTimer {
    static final int MAX_SECONDS=999*60+59;
    private static final int FADE=RATE/200; // 5 ms, so a sustained click doesn't cut off sharply.
    private final LongSupplier elapsedMillis;
    // Pausing releases the AudioTrack. Keep the unplayed frames and beat grid
    // together so a different tool can use audio without losing our place.
    private record Limit(int seconds,long frames,long deadlineMs,Signal.Clock pausedBeat){}
    private volatile Limit limit;

    MetronomeTimer(LongSupplier elapsedMillis){this.elapsedMillis=elapsedMillis;}
    int duration(){Limit current=limit;return current==null?0:current.seconds;}
    synchronized void set(int seconds,long frame){
        limit=seconds>0&&seconds<=MAX_SECONDS
            ?new Limit(seconds,frame+(long)seconds*RATE,elapsedMillis.getAsLong()+seconds*1000L,null):null;
    }
    synchronized void restart(){set(duration(),0);}
    boolean paused(){Limit current=limit;return current!=null&&current.pausedBeat!=null;}
    synchronized void pause(long frame,Signal.Clock beat){
        if(limit==null||paused())return;
        long remaining=framesLeft(frame);
        if(remaining>0)limit=new Limit(limit.seconds,remaining,0,beat);
    }
    synchronized Signal.Clock start(Signal.Clock fresh){
        if(!paused()){
            restart();
            return fresh;
        }
        Limit saved=limit;
        long millis=(saved.frames*1000+RATE-1)/RATE;
        limit=new Limit(saved.seconds,saved.frames,elapsedMillis.getAsLong()+millis,null);
        return saved.pausedBeat;
    }
    long framesLeft(long frame){
        Limit current=limit;
        if(current==null)return Long.MAX_VALUE;
        if(current.pausedBeat!=null)return current.frames;
        // A stalled output device must not extend practice. In normal playback
        // the sample limit wins because the speaker buffers audio ahead.
        long millis=current.deadlineMs-elapsedMillis.getAsLong();
        return Math.max(0,Math.min(current.frames-frame,millis*RATE/1000));
    }
    int secondsLeft(long frame){
        long left=framesLeft(frame);
        return left==Long.MAX_VALUE?0:(int)((left+RATE-1)/RATE);
    }

    static void fade(short[] stereo,int frames,long left){
        if(left>frames+FADE)return;
        for(int i=(int)Math.max(0,left-FADE);i<frames;i++){
            int gain=(int)(left-i-1);
            stereo[2*i]=(short)(stereo[2*i]*gain/FADE);
            stereo[2*i+1]=(short)(stereo[2*i+1]*gain/FADE);
        }
    }

    static int parse(String minutes,String seconds){
        try{
            int m=minutes.isEmpty()?0:Integer.parseInt(minutes);
            int s=seconds.isEmpty()?0:Integer.parseInt(seconds);
            if(m>=0&&m<=999&&s>=0&&s<60)return m*60+s;
        }catch(NumberFormatException ignored){}
        return -1;
    }
    static String time(int seconds){
        return seconds>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
                :String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);
    }
}
