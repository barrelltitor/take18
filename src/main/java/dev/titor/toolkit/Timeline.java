package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import static java.lang.Math.*;

final class Timeline implements Closeable {
    static final int BLOCK=480;
    static final class Take {
        final File file;
        volatile int offset;
        volatile int gain=90,pan; // -100 left, 0 center, +100 right
        volatile boolean muted,removed;
        boolean overdub;
        String timingPair="";
        int measured=OverdubTiming.UNKNOWN;
        String timingKey(){return "overdub."+timingPair;}
        Take(File file){this.file=file;}
        long frames(){return file.length()/2;}
        long start(){return offset*48L;}
    }
    private static final class Source {
        final RandomAccessFile audio;
        final long length;
        long start;
        final Take take;
        final int gain,pan;
        int left=-1,right=-1;
        // The render thread owns this small read-ahead window and the file cursor.
        final byte[] pcm=new byte[16*BLOCK*2];
        long first,after;
        Source(Take take,long frames)throws IOException{
            audio=new RandomAccessFile(take.file,"r");
            start=take.start();length=frames;this.take=take;
            gain=take.gain;pan=take.pan;
        }
        int locate(long frame,int count)throws IOException{
            if(frame<first||frame+count>after){
                if(frame!=after)audio.seek(frame*2);
                int n=(int)min(length-frame,pcm.length/2);
                audio.readFully(pcm,0,n*2);
                first=frame;after=frame+n;
            }
            return (int)(frame-first)*2;
        }
    }
    private final List<Source> parts=new ArrayList<>();
    private final int[] sum=new int[BLOCK],right=new int[BLOCK];
    private long fadeEnd;
    long end;
    Timeline(List<Take> takes)throws IOException{this(takes,false);}
    // Keep silent sources available for live unmute, never for a recording or export.
    Timeline(List<Take> takes,boolean playback)throws IOException{
        try{
            for(Take t:takes)if(playback||!t.muted){
                long frames=t.frames();
                if(frames==0)continue;
                Source s=new Source(t,frames);parts.add(s);
                if(!t.muted)end=max(end,s.start+s.length);
            }
        }catch(IOException ex){close();throw ex;}
    }
    // Only the playback thread follows edits. Recording and WAV export keep fixed offsets.
    private static final int FADE=Signal.RATE/250; // 4 ms
    boolean readLive(long frame,short[] out)throws IOException{
        long previousEnd=end;
        mix(frame,out,true);
        return frame<end||frame<previousEnd; // Deliver the last fade if the tail moved behind us.
    }
    // Only submit valid frames, so repeating a partial block never inserts silence.
    int playbackFrames(long frame,short[] stereo)throws IOException{
        if(!readLive(frame,stereo))return 0;
        return (int)max(0,min(BLOCK,max(end,fadeEnd)-frame));
    }
    void read(long frame,short[] out)throws IOException{
        mix(frame,out,false);
    }
    private void mix(long frame,short[] out,boolean live)throws IOException{
        boolean stereo=out.length==BLOCK*2;
        Arrays.fill(sum,0);
        if(stereo)Arrays.fill(right,0);
        long latest=0,all=0;
        fadeEnd=0;
        for(int p=0;p<parts.size();p++){
            Source s=parts.get(p);
            long start=live?s.take.start():s.start;
            boolean muted=live&&s.take.muted;
            int gain=live?s.take.gain:s.gain;
            int pan=stereo?(live?s.take.pan:s.pan):0;
            int left=muted?0:gain*(100-max(0,pan));
            int rightGain=muted||!stereo?0:gain*(100+min(0,pan));
            int oldLeft=s.left<0?left:s.left,oldRight=s.right<0?rightGain:s.right;
            boolean removed=live&&s.take.removed;
            if(removed||start!=s.start){
                add(s,frame,s.start,oldLeft,oldRight,0,0,FADE);
                if(removed){
                    parts.remove(p--);
                    s.audio.close();
                    continue;
                }
                oldLeft=oldRight=0;
            }
            int ramp=(oldLeft==0&&oldRight==0||left==0&&rightGain==0)?FADE:Signal.RATE/1000;
            add(s,frame,start,oldLeft,oldRight,left,rightGain,ramp);
            s.start=start;s.left=left;s.right=rightGain;
            if(!muted)latest=max(latest,start+s.length);
            all=max(all,start+s.length);
        }
        // Keep the playhead moving while auditioning a temporarily all-muted mix.
        if(live)end=latest==0?all:latest;
        if(stereo){
            for(int i=0;i<BLOCK;i++){out[2*i]=limit(sum[i]);out[2*i+1]=limit(right[i]);}
        }else for(int i=0;i<BLOCK;i++)out[i]=limit(sum[i]);
    }
    // Fade relative to the output block so a move into or out of silence also ramps.
    private void add(Source s,long frame,long start,int fromLeft,int fromRight,int toLeft,int toRight,int ramp)throws IOException{
        boolean silent=toLeft==0&&toRight==0;
        if(silent&&fromLeft==0&&fromRight==0)return;
        long from=max(frame,start),to=min(start+s.length,frame+(silent?ramp:BLOCK));
        if(from>=to)return;
        if(silent)fadeEnd=max(fadeEnd,to);
        int count=(int)(to-from);
        byte[] bytes=s.pcm;
        int offset=s.locate(from-start,count);
        if(fromLeft==toLeft&&fromRight==toRight)ramp=0;
        for(int i=offset,j=(int)(from-frame);i<offset+count*2;i+=2,j++){
            int value=(bytes[i]&255)|(bytes[i+1]<<8);
            int l=toLeft,r=toRight;
            if(j<ramp){
                l=fromLeft+(toLeft-fromLeft)*j/ramp;
                r=fromRight+(toRight-fromRight)*j/ramp;
            }
            sum[j]+=value*l/10000;
            if(r!=0)right[j]+=value*r/10000;
        }
    }
    static short limit(int n){
        if(abs(n)<26000)return (short)n;
        return (short)copySign(26000+6760*tanh((abs(n)-26000)/6760.0),n);
    }
    static void pcm(short[] samples,int n,byte[] buffer,OutputStream out)throws IOException{
        for(int i=0;i<n;i++){buffer[2*i]=(byte)samples[i];buffer[2*i+1]=(byte)(samples[i]>>8);}
        out.write(buffer,0,n*2);
    }
    void export(OutputStream dest)throws IOException{
        int channels=parts.stream().anyMatch(s->s.pan!=0)?2:1;
        int stride=channels*2;
        if(end<=0||end>4294967259L/stride)throw new IOException("Choose a shorter audible mix for WAV export");
        DataOutputStream d=new DataOutputStream(dest);
        d.writeBytes("RIFF");d.writeInt(Integer.reverseBytes((int)(36+end*stride)));
        d.writeBytes("WAVEfmt ");d.writeInt(Integer.reverseBytes(16));
        d.writeShort(Short.reverseBytes((short)1)); // PCM
        d.writeShort(Short.reverseBytes((short)channels));
        d.writeInt(Integer.reverseBytes(Signal.RATE));
        d.writeInt(Integer.reverseBytes(Signal.RATE*stride));d.writeShort(Short.reverseBytes((short)stride));d.writeShort(Short.reverseBytes((short)16));
        d.writeBytes("data");d.writeInt(Integer.reverseBytes((int)(end*stride)));
        short[] block=new short[BLOCK*channels];
        byte[] raw=new byte[BLOCK*stride];
        for(long frame=0;frame<end;frame+=BLOCK){
            read(frame,block);pcm(block,(int)min(BLOCK,end-frame)*channels,raw,d);
        }
        d.flush();
    }
    public void close(){
        for(Source s:parts)try{s.audio.close();}catch(IOException ignored){}
    }
}
