package dev.titor.toolkit;

import java.io.*;

/** A bounded preview of a 48 kHz mono PCM take. Each bar covers a distinct time span. */
final class Waveform {
    static final int BINS=128;
    private static final int MAX_SAMPLES=1024;

    static float[] read(File file)throws IOException{
        float[] peaks=new float[BINS];
        byte[] bytes=new byte[MAX_SAMPLES*2];
        try(RandomAccessFile audio=new RandomAccessFile(file,"r")){
            long frames=audio.length()/2;
            long cursor=0;
            for(int i=0;i<BINS;i++){
                long start=frames*i/BINS, end=frames*(i+1)/BINS;
                int count=(int)Math.min(end-start,MAX_SAMPLES);
                if(count==0)continue;
                // Keep the first attack and final release in the preview of long takes.
                if(i==BINS-1)start=end-count;
                if(cursor!=start)audio.seek(start*2);
                audio.readFully(bytes,0,count*2);
                cursor=start+count;
                int peak=0;
                for(int k=0;k<count*2;k+=2){
                    int sample=(bytes[k]&255)|(bytes[k+1]<<8);
                    peak=Math.max(peak,Math.abs(sample));
                }
                peaks[i]=peak/32768f;
            }
        }
        return peaks;
    }
}
