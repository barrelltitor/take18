package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PracticeTest {
    @Test public void renameUndoAndRedoFollowOnlyTheRename(){
        History h=new History();
        String[] label={"Lead"};
        h.change("A","B",forward->label[0]=forward?"Lead":"Guitar");
        h.change("B","C");
        assertEquals("B",h.move("C",false));assertEquals("Lead",label[0]);
        assertEquals("A",h.move("B",false));assertEquals("Guitar",label[0]);
        assertEquals("B",h.move("A",true));assertEquals("Lead",label[0]);
    }
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void delayedChirpsInNoise()throws Exception{
        short[] pcm=new short[Calibration.END];
        Random noise=new Random(18);
        for(int i=0;i<pcm.length;i++)pcm[i]=(short)(Calibration.sample(i-48*183)/3+noise.nextInt(501)-250);
        assertEquals(-183,Calibration.measure(pcm));
        Arrays.fill(pcm,(short)0);
        assertThrows(IOException.class,()->Calibration.measure(pcm));
        for(int i=0;i<pcm.length;i++)pcm[i]=Calibration.sample(i-(i<48000?2400:4800));
        assertThrows(IOException.class,()->Calibration.measure(pcm));
    }
    @Test public void tuningNotes(){
        assertArrayEquals(new int[]{38,45,50,55,59,64},Tuning.parse("d2 A2 D3 G3 B3 E4"));
        assertArrayEquals(new int[]{39,39,39,39},Tuning.parse("D#2 Eb2 D♯2 E♭2"));
        assertArrayEquals(new int[]{21,76,88,100,112},Tuning.parse("A0 E5 E6 E7 E8"));
        assertThrows(IllegalArgumentException.class,()->Tuning.parse("F8"));
        assertThrows(IllegalArgumentException.class,()->Tuning.parse("G#0"));
        assertThrows(IllegalArgumentException.class,()->Tuning.parse("X3"));
        assertThrows(IllegalArgumentException.class,()->Tuning.parse(" "));
    }
    @Test public void historyBranches(){
        History h=new History();
        h.change("A","B");h.change("B","B");h.change("B","C");
        assertEquals("B",h.move("C",false));assertEquals("C",h.move("B",true));
        assertEquals("B",h.move("C",false));h.change("B","D");assertFalse(h.available(true));
    }
    @Test public void backupAndCorruption()throws Exception{
        File input=temp.newFolder(),stage=temp.newFolder();
        byte[] raw=new byte[400000];new Random(20).nextBytes(raw);
        java.nio.file.Files.write(new File(input,"Take 123.pcm").toPath(),raw);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Archive.write(bytes,input,"lyrics ♭");
        byte[] copy=bytes.toByteArray();
        assertEquals("lyrics ♭",Archive.read(new ByteArrayInputStream(copy),stage));
        assertArrayEquals(raw,java.nio.file.Files.readAllBytes(new File(stage,"Take 123.pcm").toPath()));
        copy[812]^=1;
        assertThrows(IOException.class,()->Archive.read(new ByteArrayInputStream(copy),temp.newFolder()));
        assertThrows(IOException.class,()->Archive.read(new ByteArrayInputStream(copy,0,500),temp.newFolder()));
    }
    @Test public void transientNoiseAndDropouts(){
        Signal.PitchFilter f=new Signal.PitchFilter();
        assertEquals(0,f.update(110),0);
        assertEquals(110,f.update(110),.01);
        assertEquals(110,f.update(220),.01);
        assertEquals(110,f.update(0),.01);
        assertEquals(110,f.update(110),.01);
        f.update(0);f.update(0);assertEquals(0,f.update(0),0);
    }
    @Test public void gapReturnsOnBeat(){
        Signal.Clock c=new Signal.Clock();
        int[] peaks=new int[3];
        for(int i=0;i<3*96000;i++){
            int v=c.tick(120,4,2,1,1);
            if(!c.silent(1))peaks[i/96000]=Math.max(peaks[i/96000],Math.abs(v));
        }
        assertTrue(peaks[0]>0);assertEquals(0,peaks[1]);assertEquals(peaks[0],peaks[2]);
    }
}
