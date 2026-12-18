package dev.titor.toolkit;

import java.io.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class WaveformTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    @Test public void shortAttackDoesNotBleedIntoEarlierBars()throws IOException{
        File take=temp.newFile();
        try(RandomAccessFile f=new RandomAccessFile(take,"rw")){
            f.setLength(2*48000);
            f.seek(48000);
            f.write(0);f.write(128); // -32768 halfway through one second
        }
        float[] bins=Waveform.read(take);
        for(int i=0;i<bins.length;i++)assertEquals(i==64?1f:0f,bins[i],0f);
    }

    @Test public void longClipRetainsBothEnds()throws IOException{
        File take=temp.newFile();
        try(RandomAccessFile f=new RandomAccessFile(take,"rw")){
            f.write(0);f.write(64);
            f.seek(48000*2*180-2);
            f.write(255);f.write(127);
        }
        float[] bins=Waveform.read(take);
        assertEquals(.5f,bins[0],0f);
        assertEquals(32767/32768f,bins[bins.length-1],0f);
    }

    @Test public void incompleteSampleIsIgnored()throws IOException{
        File take=temp.newFile();
        try(FileOutputStream file=new FileOutputStream(take)){file.write(255);}
        assertArrayEquals(new float[128],Waveform.read(take),0f);
    }
}
