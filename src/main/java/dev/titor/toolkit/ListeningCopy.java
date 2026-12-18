package dev.titor.toolkit;

import android.media.*;
import java.io.*;
import java.nio.*;
import java.util.List;

/** Stream the same stereo mix as playback into one AAC-LC track. */
final class ListeningCopy {
    static void write(List<Timeline.Take> layers,File file)throws IOException{
        try(Timeline mix=new Timeline(layers)){
            if(mix.end<=0)throw new IOException("No audible layers.");
            MediaFormat format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,Signal.RATE,2);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE,192000);
            MediaCodec codec=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            try{
                codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                codec.start();
                MediaMuxer mux=new MediaMuxer(file.getPath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                try{encode(mix,codec,mux);}finally{mux.release();}
            }finally{codec.release();}
        }
    }
    private static void encode(Timeline mix,MediaCodec codec,MediaMuxer mux)throws IOException{
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        short[] block=new short[Timeline.BLOCK*2];
        // Some AAC encoders delay the signal by two access units and drop
        // a partial block at EOS. Flush the last transient with three silent units.
        long end=mix.end+3*1024L;
        long frame=0,lastProgress=System.nanoTime();
        boolean sentEnd=false;
        int track=-1;
        while(true){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(System.nanoTime()-lastProgress>15_000_000_000L)throw new IOException("Audio encoder timed out.");
            if(!sentEnd){
                int input=codec.dequeueInputBuffer(5000);
                if(input>=0){
                    ByteBuffer pcm=codec.getInputBuffer(input);
                    if(pcm==null||pcm.capacity()<block.length*2)throw new IOException("Audio encoder unavailable.");
                    pcm.clear();pcm.order(ByteOrder.LITTLE_ENDIAN);
                    long pts=frame*1_000_000L/Signal.RATE;
                    while(frame<end&&pcm.remaining()>=block.length*2){
                        mix.read(frame,block);
                        int frames=(int)Math.min(Timeline.BLOCK,end-frame);
                        pcm.asShortBuffer().put(block,0,frames*2);
                        pcm.position(pcm.position()+frames*4);frame+=frames;
                    }
                    sentEnd=pcm.position()==0;
                    codec.queueInputBuffer(input,0,pcm.position(),pts,sentEnd?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                    lastProgress=System.nanoTime();
                }
            }
            int output=codec.dequeueOutputBuffer(info,sentEnd?10000:0);
            if(output==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                track=mux.addTrack(codec.getOutputFormat());mux.start();
            }else if(output>=0){
                try{
                    if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        ByteBuffer data=codec.getOutputBuffer(output);
                        if(track<0||data==null)throw new IOException("Audio encoder returned no data.");
                        mux.writeSampleData(track,data,info);
                    }
                }finally{codec.releaseOutputBuffer(output,false);}
                if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0){mux.stop();return;}
                lastProgress=System.nanoTime();
            }
        }
    }
}
