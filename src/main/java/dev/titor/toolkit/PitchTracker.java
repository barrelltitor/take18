package dev.titor.toolkit;

import java.util.Arrays;
import static java.lang.Math.*;

/** Monophonic tuner. Downsample 48 kHz audio, then examine one spectrum every 10 ms.
 *  Keep the audio path allocation-free and independent of the microphone's read size. */
final class PitchTracker {
    static final class Target {
        final int reference,lock;
        final int[] strings;
        Target(int reference,int lock,int[] strings){
            this.reference=reference;this.lock=lock;this.strings=strings;
        }
    }
    private static final int DECIMATION=4;
    static final int RATE=Signal.RATE/DECIMATION;
    private static final int HOP=RATE/100;
    private static final int N=2048, MAX=16*HOP, HISTORY=4;
    private static final int STEADY_HOPS=10, OCTAVE_HOPS=6;
    private static final double STEP=2*PI/N;
    private final double[] real=new double[N],imag=new double[N],power=new double[N/2],
        cosTable=new double[N/2],sinTable=new double[N/2],samples=new double[MAX],
        block=new double[HOP],window=new double[MAX];
    private final double[] peaks=new double[N/2],background=new double[N/2];
    private final int[] ranked=new int[12];
    private final double[][] phases=new double[HISTORY][N/2];
    private final long[] phaseAt=new long[HISTORY];
    private final MainsFilter mains=new MainsFilter();
    private final Signal.PitchFilter filter=new Signal.PitchFilter();
    private Target target;
    private int filled,pending,decimation,lastSize,limit,phaseIndex;
    private long total;
    private double sum,dc,floor,recentEnergy,blockEnergy;
    private double minHz,maxHz,lastTone,lastStable;
    private int peakCount,bestPartial,steadyFrames,octaveFrames;
    private double strongest,best,result,coherence,energyScale;
    double phase;

    PitchTracker(){
        for(int i=0;i<N/2;i++){cosTable[i]=cos(STEP*i);sinTable[i]=sin(STEP*i);}
    }
    private void reset(Target next){
        target=next;
        filter.reset();mains.reset();
        filled=pending=decimation=steadyFrames=octaveFrames=0;
        lastTone=lastStable=recentEnergy=sum=dc=phase=0;
        floor=.00016;
        Arrays.fill(background,0);
        Arrays.fill(phaseAt,-1);
        minHz=27;maxHz=1700;
        if(target.lock>=0||target.strings.length>0){
            int low=target.lock,high=target.lock;
            if(target.lock<0){
                low=127;high=0;
                for(int s:target.strings){low=min(low,s);high=max(high,s);}
            }
            // Leave room either side of the open strings for detuned instruments.
            minHz=max(minHz,Signal.hz(low-3.1,target.reference));
            maxHz=min(maxHz,Signal.hz(high+3.1,target.reference));
        }
        // Give the lowest strings at least four cycles once the attack settles.
        limit=minHz>=62?10*HOP:12*HOP;
        if(minHz<40&&target.strings.length>0)limit=MAX;
    }

    double push(short[] pcm,int count,Target next){
        if(target!=next)reset(next);
        for(int i=0;i<count;i++){
            sum+=pcm[i];
            if(++decimation==DECIMATION){
                double v=sum/(32768*DECIMATION);
                dc+=.006*(v-dc);
                block[pending++]=v-dc;
                sum=0;decimation=0;
                if(pending==HOP){
                    processBlock();
                    pending=0;
                }
            }
        }
        return lastStable;
    }

    private void processBlock(){
        mains.process(block);
        System.arraycopy(samples,HOP,samples,0,MAX-HOP);
        System.arraycopy(block,0,samples,MAX-HOP,HOP);
        blockEnergy=0;
        for(double v:block)blockEnergy+=v*v;
        total+=HOP;filled=min(limit,filled+HOP);
        // Keep the attack and its lead-in, dropping the previous string or room noise.
        if(filled>=5*HOP&&blockEnergy>max(1e-5,4*recentEnergy)){
            filled=2*HOP;
            lastTone=lastStable=0;
            steadyFrames=octaveFrames=0;
            filter.reset();
        }
        recentEnergy+=.28*(blockEnergy-recentEnergy);
        if(filled<4*HOP)return;
        double hz=estimate(filled);
        lastTone=hz;
        // A fading note may lose its odd partials for a few frames. Confirm
        // the octave change, unless a fresh attack has reset the tracker.
        boolean jump=lastStable>0&&hz>0&&abs(max(hz,lastStable)/min(hz,lastStable)-2)<.045;
        if(jump&&steadyFrames>=STEADY_HOPS&&++octaveFrames<OCTAVE_HOPS)return;
        octaveFrames=0;
        steadyFrames=abs(lastStable-hz)<.022*hz?min(steadyFrames+1,STEADY_HOPS):0;
        lastStable=filter.update(hz);
        if(target.strings.length==0&&target.lock<0){
            int desired=lastStable>0&&lastStable<72?MAX:12*HOP;
            if(desired!=limit){
                limit=desired;
                Arrays.fill(phaseAt,-1);
            }
        }
        if(lastStable>0&&hz>0&&abs(hz-lastStable)<.04*hz)measurePhase(lastStable);
    }

    private void fft(){
        for(int i=0,j=0;i<N;i++){
            if(i<j){
                double t=real[i];real[i]=real[j];real[j]=t;
                t=imag[i];imag[i]=imag[j];imag[j]=t;
            }
            int bit=N>>1;
            while(bit>0&&(j&bit)!=0){j^=bit;bit>>=1;}
            j|=bit;
        }
        for(int size=2;size<=N;size*=2){
            int half=size/2;
            for(int start=0;start<N;start+=size)for(int j=0;j<half;j++){
                int k=j*(N/size),a=start+j,b=a+half;
                double x=real[b]*cosTable[k]+imag[b]*sinTable[k];
                double y=imag[b]*cosTable[k]-real[b]*sinTable[k];
                real[b]=real[a]-x;imag[b]=imag[a]-y;
                real[a]+=x;imag[a]+=y;
            }
        }
    }

    private double estimate(int n){
        if(n!=lastSize){
            for(int i=0;i<n;i++)window[i]=.5-.5*cos(2*PI*i/(n-1));
            lastSize=n;
        }
        double energy=0;
        for(int i=0;i<n;i++){
            double v=samples[MAX-n+i];
            real[i]=v*window[i];imag[i]=0;energy+=v*v;
        }
        Arrays.fill(real,n,N,0);
        Arrays.fill(imag,n,N,0);
        double rms=sqrt(energy/n);
        if(rms<max(.00012,floor*.8)){
            floor+=.12*(rms-floor);
            for(int k=0;k<background.length;k++)background[k]*=.75;
            return 0;
        }
        fft();
        energyScale=energy*n;
        findPeaks();
        savePhase();
        best=result=coherence=0;
        if(strongest>=energyScale*.004){
            // A weak or absent fundamental can still be heard in a pair of partials.
            for(int i=0;i<min(5,peakCount);i++){
                double peak=peaks[ranked[i]];
                for(int h=1;h<=6;h++){
                    double f=peak/h;
                    if(f<minHz*.97||n*f<2.35*RATE)break;
                    if(f<=maxHz*1.03)score(f);
                }
            }
        }
        boolean held=abs(lastStable-result)<.022*result;
        if(!held&&blockEnergy*n<.24*HOP*energy)result=0;
        if(!held&&result>0&&!periodic(n))result=0;
        // A rejected loud harmonic may be part of the next pluck. Avoid
        // learning it as background just because a string is locked.
        if(result==0&&n>=8*HOP&&(target.lock<0||strongest<energyScale*.06)){
            floor+=.08*(rms-floor);
            for(int k=0;k<power.length;k++){
                double p=real[k]*real[k]+imag[k]*imag[k];
                background[k]+=(p-background[k])*(p<background[k]?.25:.08);
            }
        }
        // Smooth adjacent noisy estimates only. Do not average across a tuning change.
        if(n==limit&&result>0&&coherence<.08&&abs(lastTone-result)<result*.007)
            result=.85*lastTone+.15*result;
        return result;
    }

    private boolean periodic(int n){
        if(coherence<.024)return false;
        if(coherence>=.052)return true;
        int lag=(int)round(RATE/result);
        double correlation=0,norm=0;
        for(int i=MAX-n+lag;i<MAX;i+=2){
            double a=samples[i],b=samples[i-lag];
            correlation+=2*a*b;
            norm+=a*a+b*b;
        }
        return correlation>=.40*norm;
    }

    private void findPeaks(){
        peakCount=0;strongest=0;
        for(int i=0;i<N/2;i++){
            double p=real[i]*real[i]+imag[i]*imag[i];
            if(lastSize==limit&&p<background[i]*.1)background[i]*=.85;
            power[i]=max(0,p-1.6*background[i]);
            peaks[i]=0;
        }
        for(int k=4;k<power.length-1;k++){
            double p=power[k];
            if(p<energyScale*.00023||p<power[k-1]||p<=power[k+1])continue;
            double f=peakHz(k);
            if(f<minHz*.98)continue;
            peaks[k]=f;
            int pos=peakCount;
            while(pos>0&&p>power[ranked[pos-1]]){
                if(pos<ranked.length)ranked[pos]=ranked[pos-1];
                pos--;
            }
            if(pos<ranked.length){ranked[pos]=k;peakCount=min(ranked.length,peakCount+1);}
            strongest=max(strongest,p);
        }
    }

    // Reject subharmonics whose only evidence is e.g. the 2nd and 4th partials.
    // Fitting frequency / h against (h² - 1) compensates for stiff strings.
    private void score(double f){
        double base=energyScale;
        double weight=0,frequency=0,support=0,x=0,xx=0,xy=0,energy=0,root=0,rootHz=0;
        int divisor=0,count=0,loudest=1;
        double top=0,oddSupport=0;
        for(int h=1;h<=8;h++){
            double bin=f*h*N/RATE;
            int center=(int)round(bin);
            if(center>=power.length-1)break;
            int k=0;
            int span=min(9,1+(int)(.001*bin+.00035*bin*h*h));
            for(int j=max(4,center-span);j<=min(power.length-2,center+span);j++){
                if(peaks[j]>0&&(k==0||power[j]>power[k]))k=j;
            }
            if(k==0||power[k]<strongest*.009)continue;
            double freq=peaks[k]/h;
            if(abs(freq/f-1)>.032)continue;
            int a=divisor,b=h;
            while(b!=0){int r=a%b;a=b;b=r;}
            divisor=a;count++;
            if(power[k]>top){top=power[k];loudest=h;}
            double strength=sqrt(power[k]/strongest);
            if(h==1){root=strength;rootHz=freq;}
            else if(h%2!=0)oddSupport=max(oddSupport,strength);
            energy+=power[k];
            support+=strength/(1+.08*(h-1));
            double w=strength*strength*h*min(3,h);
            double u=h*h-1;
            x+=w*u;xx+=w*u*u;xy+=w*u*freq;
            weight+=w;frequency+=w*freq;
        }
        if(count==0||divisor!=1||energy<base*(count==1?.033:.018))return;
        if(root==0&&count<3&&(loudest>3||energy<1.014*top))return;
        double refined=frequency/weight;
        double spread=weight*xx-x*x;
        if(count>=3&&spread>1e-8){
            double slope=(weight*xy-x*frequency)/spread;
            refined-=min(.0006*refined,max(0,slope))*x/weight;
        }
        // Isolated tones should not get dragged around by coincident noise
        // peaks. A strong higher partial has far more leverage in the fit.
        if(root==1&&energy<1.05*top)refined=rootHz;
        else if(root>.7&&energy>base*.075){
            double focus=min(1,(root-.7)*3)*min(1,(energy/base-.075)*30);
            // With few cycles in the window, a nearby fan tone can shift
            // the lowest peak. Trust the harmonic fit unless the root
            // dominates, then fade back to the root over 10 to 15 cycles.
            double rootShare=root*root*strongest/energy;
            double cycles=refined*lastSize/RATE;
            double confidence=max((rootShare-.4)*4,(cycles-10)/5);
            focus*=min(1,max(0,confidence));
            refined+=(rootHz-refined)*focus*.85;
        }
        // A weaker, unrelated low tone can sit near half the measured pitch.
        // Don't invent a sub-octave if the apparent root misses the fitted
        // harmonic series by more than the peak uncertainty.
        if(loudest==2&&root>0&&root<.7&&oddSupport<.18
                &&abs(rootHz-refined)>max(.85,refined*.013))return;
        if(refined<minHz||refined>maxHz)return;
        double score=support+.18*sqrt(energy/strongest);
        if(target.strings.length>0){
            double note=Signal.note(refined,target.reference);
            double distance=abs(note-Signal.nearest(note,target.strings));
            score+=.14*max(0,1-distance/2.5);
        }
        if(score>best){best=score;result=refined;bestPartial=loudest;coherence=energy/base;}
    }

    // Interpolate a Hann-windowed peak between bins, then unwrap its phase
    // against the same bin four hops ago. Only compare equal-sized windows.
    private double peakHz(int k){
        double a=log(power[k-1]+1e-24),b=log(power[k]),c=log(power[k+1]+1e-24);
        double d=.5*(a-c)/(a+c-2*b);
        // A log parabola slightly overestimates the offset of a Hann peak.
        // Approximate the bias from sinc(x)/(1-x²) at this zero-padding ratio.
        double ratio=(lastSize-1.0)/N,r2=ratio*ratio;
        d-=(.064+(.011+.085*d*d)*r2)*r2*d*(1-4*d*d);
        double hz=(k+d)*RATE/N;
        double angle=atan2(imag[k],real[k])/(2*PI);
        int j=phaseIndex;
        double elapsed=(total-phaseAt[j])/(double)RATE;
        double old=phases[j][k];
        if(phaseAt[j]>=0&&elapsed<.05&&lastSize==limit&&Double.isFinite(old)){
            double cycles=angle-old;
            double offset=IEEEremainder(cycles-hz*elapsed,1)/elapsed;
            if(abs(offset)<min(4,hz*.019))hz+=offset*.84*min(1,max(0,1.30-10*power[k]/energyScale));
        }
        return hz;
    }

    private void savePhase(){
        int j=phaseIndex;
        phaseAt[j]=total;
        Arrays.fill(phases[j],Double.NaN);
        if(lastSize==limit){
            for(int i=0;i<peakCount;i++){
                for(int k=ranked[i]-1;k<=ranked[i]+1;k++)phases[j][k]=atan2(imag[k],real[k])/(2*PI);
            }
        }
        phaseIndex=(phaseIndex+1)%HISTORY;
    }

    // Compare the input phase with a continuous oscillator at the selected note.
    private void measurePhase(double hz){
        int note=target.lock>=0?target.lock:Signal.nearest(Signal.note(hz,target.reference),target.strings);
        double goal=Signal.hz(note,target.reference);
        int harmonic=bestPartial;
        int k=min(power.length-1,(int)round(hz*harmonic*N/RATE));
        double center=(lastSize-1)*.5;
        double cycles=atan2(imag[k],real[k])/(2*PI)+k*center/N
            -goal*harmonic*(total-lastSize+center)/RATE;
        phase=cycles-floor(cycles);
    }
}
