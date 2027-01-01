package dev.titor.toolkit;

import android.media.*;
import android.os.Process;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static dev.titor.toolkit.Signal.RATE;
import static dev.titor.toolkit.Timeline.BLOCK;

final class Engine {
    interface Events { void finished(Timeline.Take take,String error); }
    enum Mode { IDLE, CALIBRATE, TONE, CLICK, TUNE, PLAY, RECORD }
    volatile Mode mode=Mode.IDLE;
    volatile int bpm=100,beats=4,division=1,voice,mask=1,beat=-1,volume=75;
    volatile boolean stopped,repeat,paused;
    volatile Signal.Monitor monitor;
    AudioManager audio;
    volatile MicInput selectedInput=MicInput.AUTO;
    private MicInput activeInput=MicInput.AUTO;
    private int routedId;
    private boolean focusAccepted;
    volatile String route;
    private AudioDeviceInfo checkRoute(AudioRecord mic)throws IOException{
        AudioDeviceInfo d=mic.getRoutedDevice();
        if(d==null){
            if(activeInput.kind!=MicInput.Kind.AUTO)throw new IOException("Cannot verify microphone. Try Auto.");
            route=null;routedId=-1;return null;
        }
        if(!activeInput.accepts(d.getId(),d.getType()))
            throw new IOException("Android used "+MicInput.port(d).name()+" instead. Choose another mic or Auto.");
        if(d.getId()!=routedId){
            routedId=d.getId();
            route=activeInput.routeName(MicInput.port(d),focusAccepted);
        }
        return d;
    }
    volatile int gap,countIn,countdown;
    final MetronomeTimer timer=new MetronomeTimer(SystemClock::elapsedRealtime);
    private volatile boolean pauseClick;
    void pauseOrStopClick(){
        if(mode!=Mode.CLICK)return;
        if(timer.duration()>0)pauseClick=true;
        else stop();
    }
    volatile boolean silentBar;
    volatile double pitch,phase;
    private volatile PitchTracker.Target target=new PitchTracker.Target(440,-1,new int[0]);
    synchronized void setTarget(int reference,int lock,int[] strings){
        if(target.lock==lock&&target.reference==reference&&target.strings==strings)return;
        target=new PitchTracker.Target(reference,lock,strings);
        pitch=phase=0;
    }
    void tone(double hz){
        if(mode!=Mode.IDLE)return;
        mode=Mode.TONE;stopped=false;
        queue.execute(()->{
            AudioTrack track=null;
            try{
                track=output();track.play();
                short[] data=new short[BLOCK*2];
                for(int start=0;start<RATE&&!stopped;start+=BLOCK){
                    for(int i=0;i<BLOCK;i++){
                        double t=(start+i)/(double)RATE;
                        double env=Math.max(0,Math.min(1,Math.min(t*70,(.9-t)*8)));
                        data[2*i]=data[2*i+1]=(short)(6000*env*Math.sin(2*Math.PI*hz*t));
                    }
                    if(track.write(data,0,data.length)<0)break;
                }
                track.stop();
            }catch(RuntimeException ignored){}
            finally{if(track!=null)track.release();events.finished(null,null);}
        });
    }
    volatile long position,duration;
    volatile int loops;
    private volatile long pendingSeek=-1;
    synchronized void seek(long frame){
        if(mode!=Mode.PLAY||stopped||duration<=0)return;
        pendingSeek=Math.max(0,Math.min(frame,duration-1));
        position=pendingSeek;
        notifyAll();
    }
    private synchronized long consumeSeek(){
        long f=pendingSeek;pendingSeek=-1;return f;
    }
    volatile float level;
    private final ExecutorService queue=Executors.newSingleThreadExecutor();
    private final Events events;
    Engine(Events events){this.events=events;}
    synchronized void setPaused(boolean value){
        paused=value;
        if(!value)notifyAll();
    }
    void stop(){stopped=true;setPaused(false);}
    void start(Mode next,List<Timeline.Take> tracks,File file){
        start(next,tracks,file,false);
    }
    void preview(List<Timeline.Take> tracks){
        start(Mode.PLAY,tracks,null,true);
    }
    private void start(Mode next,List<Timeline.Take> tracks,File file,boolean preview){
        if(mode!=Mode.IDLE)return;
        pendingSeek=-1;duration=0;loops=0;pauseClick=false;
        if(next==Mode.PLAY)duration=Timeline.duration(tracks,false);
        mode=next;stopped=false;position=0;beat=-1;pitch=0;
        // A live tuner selection can change while the old recorder winds down.
        activeInput=selectedInput;
        List<Timeline.Take> snapshot=new ArrayList<>(tracks);
        queue.execute(()->{
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            String error=null;
            Timeline.Take take=file==null?null:new Timeline.Take(file);
            try{
                if(next==Mode.TUNE)tune();
                else stream(next,snapshot,take,preview);
                if(next==Mode.CALIBRATE){
                    if(stopped||take.timingPair.isEmpty())throw new IOException("Calibration interrupted or audio route unavailable.");
                    take.offset=Calibration.measure(file);
                }
            }catch(Exception e){error="Audio stopped. "+e.getMessage();}
            finally{
                route=null;silentBar=false;countdown=0;pitch=0;beat=-1;level=0;paused=false;
                events.finished(take,error);
            }
        });
    }
    @android.annotation.SuppressLint("MissingPermission")
    private AudioRecord input()throws IOException{
        int channel=AudioFormat.CHANNEL_IN_MONO,format=AudioFormat.ENCODING_PCM_16BIT;
        int size=Math.max(16384,AudioRecord.getMinBufferSize(RATE,channel,format)*2);
        AudioRecord mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,RATE,channel,format,size);
        try{
            routedId=-1;
            activeInput=activeInput.apply(audio,mic);
            focusAccepted=activeInput.requestFocus(mic);
            mic.startRecording();
            if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Microphone unavailable");
            return mic;
        }catch(Exception e){mic.release();throw e;}
    }
    private AudioTrack output(){
        int size=AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_STEREO,AudioFormat.ENCODING_PCM_16BIT);
        return new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(Math.max(7680,size))
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build();
    }
    // Capture must drain the microphone even if a headphone write blocks.
    // Conversely, the output queue must never wait for a mic read or file write.
    private final class Capture implements AutoCloseable,Runnable {
        private final AudioRecord mic;
        private final AudioTrack speaker;
        private final Timeline.Take take;
        private final OverdubTiming timing;
        private final AudioTimestamp in=new AudioTimestamp(),out=new AudioTimestamp();
        private final Thread worker=new Thread(this,"Take18 capture");
        private volatile boolean done;
        private IOException failure;
        private int inputId=-1,outputId=-1;
        Capture(AudioTrack speaker,Timeline.Take take,boolean backing)throws IOException{
            this.speaker=speaker;this.take=take;
            timing=backing?new OverdubTiming():null;
            mic=input();
            worker.start();
        }
        private void observe(AudioDeviceInfo input){
            if(timing==null)return;
            AudioDeviceInfo output=speaker.getRoutedDevice();
            if(input!=null&&output!=null&&(input.getId()!=inputId||output.getId()!=outputId)){
                inputId=input.getId();outputId=output.getId();
                // Store a local device-pair key, without addresses or device names.
                String pair=Integer.toHexString(Objects.hash(input.getType(),input.getProductName().toString(),
                    output.getType(),output.getProductName().toString()));
                timing.route(activeInput.timingKey(pair,focusAccepted));
            }
            if(timing.ready())return;
            try{
                if(mic.getTimestamp(in,AudioTimestamp.TIMEBASE_MONOTONIC)==AudioRecord.SUCCESS&&speaker.getTimestamp(out)){
                    timing.sample(in.framePosition,in.nanoTime,out.framePosition&0xffffffffL,out.nanoTime,System.nanoTime());
                }
            }catch(IllegalStateException|UnsupportedOperationException unavailable){
                // Optional timing must not interrupt a valid recording.
            }
        }
        public void run(){
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            short[] captured=new short[BLOCK];
            byte[] raw=new byte[BLOCK*2];
            long frames=0,nextCheck=0;
            try(OutputStream save=new BufferedOutputStream(new FileOutputStream(take.file),32768)){
                while(!done&&!stopped){
                    int n=mic.read(captured,0,BLOCK,AudioRecord.READ_BLOCKING);
                    if(n<=0){
                        if(done||stopped)break;
                        throw new IOException("Microphone interrupted");
                    }
                    // Reject a misrouted stream before saving its first block as a take.
                    if(frames>=nextCheck){
                        observe(checkRoute(mic));
                        nextCheck=frames+RATE/5;
                    }
                    Timeline.pcm(captured,n,raw,save);
                    frames+=n;position=frames;
                    if(frames%12000<n)save.flush();
                    int peak=0;
                    for(int i=0;i<n;i++)peak=Math.max(peak,Math.abs((int)captured[i]));
                    level=Math.max(peak/32768f,level*.92f);
                }
            }catch(Exception e){
                failure=new IOException(e.getMessage(),e);stopped=true;
            }
        }
        public void close()throws IOException{
            done=true;
            boolean interrupted=false;
            while(worker.isAlive()){
                try{
                    worker.join(300);
                    // A disconnected input can strand a blocking read on some routes.
                    if(worker.isAlive()&&mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)mic.stop();
                }catch(InterruptedException e){interrupted=true;}
            }
            mic.release();
            if(interrupted)Thread.currentThread().interrupt();
            if(timing!=null)timing.finish(take);
            if(failure!=null)throw failure;
        }
    }
    private void stream(Mode next,List<Timeline.Take> tracks,Timeline.Take take,boolean preview)throws IOException{
        boolean record=next==Mode.RECORD||next==Mode.CALIBRATE;
        Signal.Clock pulse=preview?null:new Signal.Clock();
        if(next==Mode.CLICK)pulse.countIn(countIn,beats);
        short[] mixed=new short[BLOCK*2];
        AudioTrack speaker=null;
        try(Timeline mix=new Timeline(next==Mode.CLICK?Collections.emptyList():tracks,next==Mode.PLAY&&!preview)){
            if(next==Mode.PLAY&&mix.end==0)throw new IOException("Unmute a track first.");
            speaker=output();
            try(Capture capture=record?new Capture(speaker,take,next==Mode.CALIBRATE||mix.end>0||monitor!=null):null){
                render(next,preview,mix,speaker,pulse,mixed);
            }
        }finally{
            if(speaker!=null)speaker.release();
        }
    }
    private void render(Mode next,boolean preview,Timeline mix,AudioTrack speaker,Signal.Clock pulse,short[] mixed)throws IOException{
        boolean record=next==Mode.RECORD||next==Mode.CALIBRATE;
        long frame=0;
        Signal.Monitor priorClick=null;
        speaker.play();
        if(next==Mode.CLICK)pulse=timer.start(pulse);
        while(!stopped){
            if(next==Mode.CLICK&&pauseClick){
                timer.pause(frame,pulse);
                break;
            }
            long left=next==Mode.CLICK?timer.framesLeft(frame):Long.MAX_VALUE;
            if(left==0)break;
            int frames=(int)Math.min(BLOCK,left);
            if(next==Mode.PLAY){
                if(paused||pendingSeek>=0){
                    speaker.pause();
                    synchronized(this){
                        while(paused&&!stopped&&pendingSeek<0)try{wait();}
                        catch(InterruptedException ex){Thread.currentThread().interrupt();return;}
                    }
                    if(stopped)break;
                    long requested=consumeSeek();
                    if(requested>=0){
                        speaker.flush();
                        frame=requested;position=frame;priorClick=null;
                        if(pulse!=null)pulse.reset();
                    }
                    if(paused)continue;
                    speaker.play();
                }
                frames=mix.playbackFrames(frame,mixed);duration=mix.end;
                if(frames==0){
                    if(!repeat||mix.end<=0)break;
                    frame=0;position=0;loops++;priorClick=null;if(pulse!=null)pulse.reset();continue;
                }
            }else if(record)mix.read(frame,mixed);
            Signal.Monitor clickTrack=preview||next==Mode.CLICK?null:monitor;
            if(clickTrack!=null&&!clickTrack.sameGrid(priorClick))pulse.align(frame,clickTrack);
            priorClick=clickTrack;
            if(next==Mode.CLICK||clickTrack!=null){
                int b=clickTrack==null?bpm:clickTrack.bpm,m=clickTrack==null?beats:clickTrack.beats;
                int d=clickTrack==null?division:clickTrack.division,v=clickTrack==null?voice:clickTrack.voice;
                int a=clickTrack==null?mask:clickTrack.mask,g=clickTrack==null?volume:clickTrack.volume;
                for(int i=0;i<frames*2;i+=2){
                    int click=pulse.tick(b,m,d,v,a)*g/100;
                    if(next==Mode.CLICK&&pulse.silent(gap))click=0;
                    if(next==Mode.CLICK)mixed[i]=mixed[i+1]=Timeline.limit(click);
                    else{
                        mixed[i]=Timeline.limit(mixed[i]+click);
                        mixed[i+1]=Timeline.limit(mixed[i+1]+click);
                    }
                }
                if(next==Mode.CLICK)MetronomeTimer.fade(mixed,frames,left);
                silentBar=next==Mode.CLICK&&pulse.silent(gap);
                countdown=pulse.countdown();
                beat=silentBar?-1:pulse.beat();
            }else beat=-1;
            if(next==Mode.CALIBRATE){
                if(frame>=Calibration.END)break;
                for(int i=0;i<frames;i++)mixed[2*i]=mixed[2*i+1]=Calibration.sample(frame+i);
            }
            int sent=0;
            while(sent<frames*2&&!stopped){
                int count=speaker.write(mixed,sent,frames*2-sent,AudioTrack.WRITE_BLOCKING);
                if(count<=0)throw new IOException("Playback device unavailable");
                sent+=count;
            }
            frame+=frames;
            if(!record&&pendingSeek<0)position=frame;
            if(left==frames)break;
        }
        if(!stopped)speaker.stop();
    }
    private void tune()throws IOException{
        AudioRecord mic=input();
        short[] chunk=new short[480];
        PitchTracker tracker=new PitchTracker();
        int checks=0;
        try{
            while(!stopped){
                int n=mic.read(chunk,0,chunk.length,AudioRecord.READ_BLOCKING);
                if(checks++%20==0)checkRoute(mic);
                if(n<=0)throw new IOException("No microphone signal");
                PitchTracker.Target selected=target;
                double hz=tracker.push(chunk,n,selected);
                synchronized(this){
                    if(selected==target&&!stopped){
                        phase=tracker.phase;
                        pitch=hz;
                    }
                }
            }
        }finally{mic.release();}
    }
}
