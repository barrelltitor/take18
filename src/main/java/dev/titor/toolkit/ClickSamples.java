package dev.titor.toolkit;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Loaded once before playback. No file reads, mixing buffers or synthesis per beat. */
final class ClickSamples {
    static final int PIANO=8, BACKBEAT=9, FUNK=10, TOMS=11, SNARE=12, HATS=13, KICK=14;
    private static final short[] high=load("C5"), middle=load("Fs4"), low=load("Ds4");
    private static final short[] kick=load("kick"), snare=load("snare"), hat=load("hat"), open=load("open");
    private static final short[][] toms={load("tom0"),load("tom1"),load("tom2")};
    private static final short[] kickHat=layer(kick,hat), snareHat=layer(snare,hat);
    private static final short[] kickOpen=layer(kick,open);

    // Calling this before opening the audio device triggers class initialization.
    static void prepare(){}

    private static short[] load(String name){
        try(InputStream in=ClickSamples.class.getResourceAsStream("/metronome/"+name+".pcm")){
            if(in==null)throw new IOException("Missing sound "+name);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] buf=new byte[8192];
            for(int n;(n=in.read(buf))!=-1;)bytes.write(buf,0,n);
            short[] pcm=new short[bytes.size()/2];
            ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            return pcm;
        }catch(IOException e){throw new IllegalStateException(e);}
    }

    private static short[] layer(short[] drum,short[] cymbal){
        short[] out=new short[drum.length];
        for(int i=0;i<out.length;i++)
            out[i]=(short)((drum[i]*4+(i<cymbal.length?cymbal[i]:0))/5);
        return out;
    }

    static short[] select(int voice,int beat,int sub,int divisions,int kind){
        switch(voice){
            case PIANO: return kind==0?high:kind==1?middle:low;
            case BACKBEAT: return sub!=0?hat:beat%2==0?kickHat:snareHat;
            case FUNK:
                if(sub==0){
                    switch(beat%4){
                        case 0: return kickHat;
                        case 1: return snareHat;
                        case 2: return kickOpen;
                        default: return open;
                    }
                }
                if(sub==divisions-1){
                    if(beat%4==1)return kick;
                    if(beat%4==3)return open;
                }
                return hat;
            case TOMS: return sub==0?toms[beat%3]:hat;
            case SNARE: return snare;
            case HATS: return kind==0?open:hat;
            case KICK: return kick;
            default: throw new IllegalArgumentException("Unknown sound");
        }
    }
}
