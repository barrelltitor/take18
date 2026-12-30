package dev.titor.toolkit;

import java.util.Random;
import static java.lang.Math.*;

final class Signal {
    static final int RATE=48000;
    static final String[] DIVISIONS={"1 · Single click","2 · Eighth notes","3 · Triplets","4 · Sixteenth notes",
        "5 · Quintuplets","6 · Sextuplets","7 · Septuplets","8 · Thirty-second notes"};
    static final String[] VOICES={"Rosewood","Claves","Rim","Brush","Bell","Pulse","Glass","Drum","Piano",
        "Backbeat","Funk","Toms","Snare","Hi-hat","Kick"};
    static final String[] NAMES={"C","C♯","D","D♯","E","F","F♯","G","G♯","A","A♯","B"};
    static final String[] FLATS={"C","D♭","D","E♭","E","F","G♭","G","A♭","A","B♭","B"};
    static String name(int note,boolean flats){return (flats?FLATS:NAMES)[note%12]+(note/12-1);}
    static double hz(double note,int a){return a*pow(2,(note-69)/12);}
    static double note(double hz,int a){return 69+12*log(hz/a)/log(2);}
    static int nearest(double note,int[] strings){
        int target=(int)round(note);
        double distance=Double.MAX_VALUE;
        for(int s:strings) if(abs(s-note)<distance){distance=abs(s-note);target=s;}
        return target;
    }
    static double follow(double last,double next){
        return abs(last-next)<.35?last*.65+next*.35:next;
    }
    // Confirm sudden jumps twice and allow two missed frames before blanking the meter.
    static final class PitchFilter {
        private double prior=Double.NaN,candidate=Double.NaN;
        private int misses;
        void reset(){prior=candidate=Double.NaN;misses=0;}
        double update(double hz){
            double next=hz>0?note(hz,440):Double.NaN;
            if(abs(candidate-next)<.65||abs(prior-next)<.65){
                // Follow a deliberate turn of the tuning peg quickly, without
                // amplifying isolated jitter near the target.
                double change=next-prior;
                if(abs(change)>.06&&abs(change)<.35&&abs(candidate-next)<.10
                        &&(candidate-prior)*change>0)prior+=.65*change;
                else prior=follow(prior,next);
                misses=0;
            }else if(++misses>=3)prior=Double.NaN;
            candidate=next;
            return Double.isNaN(prior)?0:hz(prior,440);
        }
    }
    static final class Monitor {
        final int bpm,beats,division,voice,mask,volume;
        final long anchor;
        Monitor(int bpm,int beats,int division,int voice,int mask,int volume,long anchor){
            this.bpm=bpm;this.beats=beats;this.division=division;
            this.voice=voice;this.mask=mask;this.volume=volume;this.anchor=anchor;
        }
        boolean sameGrid(Monitor other){
            return other!=null&&other.bpm==bpm&&other.beats==beats
                &&other.division==division&&other.anchor==anchor;
        }
    }
    static final class Clock {
        private static final short[][][] bank=new short[ClickSamples.PIANO][3][];
        // One subdivision is always MINUTE units. Advance bpm * divisions per
        // sample; keeping the residual integral avoids drift and late downbeats.
        private static final int MINUTE=60*RATE;
        private int remaining;
        private int leadMeter,leadPending,leadBeat,counting;
        int bar=-1;
        private int index,step,release,activeDivisions=1;
        private double gain;
        private short[] sample;
        static {
            ClickSamples.prepare();
            Random rng=new Random(4121);
            int[] pitch={740,1450,1100,600,1080,415,1820};
            double[] tail={.019,.011,.008,.024,.036,.027,.02};
            double[] noise={.09,.06,.56,1.9,.015,.04,.06};
            for(int v=0;v<bank.length;v++)for(int k=0;k<3;k++){
                if(v>=7){bank[v][k]=drum(k,rng);continue;}
                short[] s=bank[v][k]=new short[4800];
                for(int i=0;i<s.length;i++){
                    double t=i/(double)RATE,p=2*PI*t*pitch[v]*(k==0?1.43:k==1?1:.8);
                    double hit=sin(p)+.36*sin((v==4?2.73:1.55)*p)*exp(-70*t);
                    double grit=noise[v]*(rng.nextDouble()*2-1)*exp(-t/(v==3?.015:.002));
                    double edge=min(1,min(i/18.0,(s.length-1-i)/500.0));
                    s[i]=(short)(tanh(hit*exp(-t/tail[v])+grit)*edge*(k==0?25800:k==1?19000:9900));
                }
            }
        }
        private static short[] drum(int kind,Random rng){
            short[] wave=new short[9600];
            double base=kind==0?95:kind==1?162:224;
            double level=kind==0?26500:kind==1?19500:10500;
            for(int i=0;i<wave.length;i++){
                double t=i/(double)RATE,phase=2*PI*base*t+10*(1-exp(-t*115));
                double sound=(sin(phase)+.42*sin(1.59*phase)*exp(-23*t))*exp(-24*t)
                    +.46*(rng.nextDouble()*2-1)*exp(-200*t);
                double edge=min(1,min(i/16.0,(wave.length-1-i)/600.0));
                wave[i]=(short)(level*edge*tanh(sound));
            }
            return wave;
        }
        boolean silent(int gap){return bar>=0&&gap>0&&bar%(gap+1)==gap;}
        void reset(){bar=-1;remaining=0;step=0;activeDivisions=1;sample=null;leadPending=counting=0;}
        void countIn(int bars,int beats){
            reset();leadMeter=beats;leadPending=beats*bars;
        }
        int countdown(){return counting;}
        // Rejoin the mix timeline when the monitor turns on during a take or loop.
        void align(long frame,Monitor click){
            leadPending=counting=0;
            activeDivisions=click.division;
            int stride=click.bpm*activeDivisions;
            // A tick belongs to the first sample on or after its exact time.
            // Look at the previous sample so a seek directly to that sample
            // still plays the hit, including on the negative side of an offset.
            long previous=(frame-click.anchor-1)*stride;
            long next=floorDiv(previous,(long)MINUTE)+1;
            remaining=MINUTE-(int)floorMod(previous,(long)MINUTE)-stride;
            int perBar=click.beats*activeDivisions;
            step=(int)floorMod(next,(long)perBar);
            bar=(int)floorDiv(next-1,(long)perBar);
            sample=null;
        }
        int tick(int bpm,int beats,int divisions,int voice,int accentMask){
            if(remaining<=0){
                counting=leadPending;
                if(counting>0){
                    // A plain pulse on each beat. Keep the fractional remainder
                    // so the first real bar starts on the same sample clock.
                    leadBeat=(leadMeter-leadPending%leadMeter)%leadMeter;
                    leadPending--;
                    accentMask=1;
                    divisions=1;
                }
                // Finish this beat on its original grid. At the boundary retain the
                // beat number, even when the number of clicks per beat changes.
                if(step%activeDivisions==0){
                    int beat=step/activeDivisions;
                    step=beat>=beats?0:beat*divisions;
                    remaining=remaining/activeDivisions*divisions;
                    activeDivisions=divisions;
                }
                divisions=activeDivisions;
                if(step==0&&counting==0)bar++;
                int beat=counting>0?leadBeat:step/divisions;
                int kind=step%divisions!=0?2:(accentMask&(1<<beat))!=0?0:1;
                if(voice<bank.length){
                    sample=bank[voice][kind];gain=1;
                }else{
                    sample=ClickSamples.select(voice,beat,step%divisions,divisions,kind);
                    gain=kind==0?1:kind==1?.74:.38;
                }
                // Let a player hear the first full beat even with no subdivisions.
                if(counting>0)gain*=.65;
                release=voice==ClickSamples.PIANO?1680:144;
                index=0;if(counting==0)step++;remaining+=MINUTE;
            }
            remaining-=bpm*activeDivisions;
            if(sample==null||index>=sample.length)return 0;
            // Fade the tail before the next subdivision even at high tempos.
            return (int)(sample[index++]*gain*min(1,max(0,remaining/(double)(bpm*activeDivisions*release))));
        }
        int beat(){return counting>0?leadBeat:max(0,step-1)/activeDivisions;}
    }
}
