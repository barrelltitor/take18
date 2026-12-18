package dev.titor.toolkit;

import java.util.Arrays;

/** Estimate where capture frame zero belongs on the backing timeline. */
final class OverdubTiming {
    static final int UNKNOWN=Integer.MIN_VALUE;
    private static final long SECOND=1_000_000_000L;
    private final int[] offsets=new int[7];
    private int count;
    private long lastMic,lastOutput;
    private boolean changedRoute;
    private String pair="";

    void route(String key){
        if(!pair.isEmpty()&&!pair.equals(key))changedRoute=true;
        pair=key;
    }
    boolean ready(){return count==offsets.length||changedRoute;}
    void sample(long micFrame,long micNs,long outputFrame,long outputNs,long now){
        if(ready()||micFrame<=lastMic||outputFrame<=lastOutput||
           micNs<now-SECOND||micNs>now+50_000_000L||outputNs<now-SECOND||outputNs>now+SECOND)return;
        // Timestamps may describe different frames. Extrapolate both to frame zero
        // using the same monotonic timebase before comparing their start times.
        double ms=(micNs-outputNs)/1e6+(outputFrame-micFrame)*1000.0/Signal.RATE;
        if(!Double.isFinite(ms)||ms < -1500||ms>150)return;
        lastMic=micFrame;lastOutput=outputFrame;
        offsets[count++]=(int)Math.round(ms);
    }
    int estimate(){
        if(changedRoute||count<3)return UNKNOWN;
        int[] values=Arrays.copyOf(offsets,count);
        Arrays.sort(values);
        int middle=values[count/2],close=0;
        for(int value:values)if(Math.abs(value-middle)<=10)close++;
        return close>=Math.max(3,count/2+1)?middle:UNKNOWN;
    }
    void finish(Timeline.Take take){
        take.timingPair=changedRoute?"":pair;
        take.measured=estimate();
        take.overdub=true;
    }
    // A saved fine adjustment follows this route's measured startup latency.
    // If either recording lacks a timestamp, reuse the user's absolute offset.
    static int aligned(int measured,int saved,int previousMeasurement){
        if(saved==UNKNOWN)return measured==UNKNOWN?0:measured;
        if(measured==UNKNOWN||previousMeasurement==UNKNOWN)return saved;
        return Math.max(-60000,Math.min(60000,measured+saved-previousMeasurement));
    }
}
