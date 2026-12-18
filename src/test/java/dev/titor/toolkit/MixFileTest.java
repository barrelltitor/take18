package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class MixFileTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private MixFile project()throws Exception{
        MixFile m=new MixFile();
        m.title="Acorduri · seară 🎵";m.bpm=117;m.voice=3;m.beats=5;m.mask=17;
        m.division=3;m.volume=63;m.anchor=-37;m.click=true;
        File a=temp.newFile(),b=temp.newFile();
        byte[] pcm=new byte[250000];new Random(82).nextBytes(pcm);
        Files.write(a.toPath(),pcm);Files.write(b.toPath(),new byte[]{2,0,3,4});
        Timeline.Take t=new Timeline.Take(a);t.offset=-75;t.gain=110;t.pan=-37;
        t.timingPair="private device";t.measured=-72;
        Timeline.Take u=new Timeline.Take(b);u.offset=120;u.pan=80;u.muted=true;
        m.add(t);m.add(u);m.add(new Timeline.Take(a));
        m.notes.add(new MixFile.Note("Lyrics","verse one",1,-1));
        m.notes.add(new MixFile.Note("Riff","5h7",3,1));
        return m;
    }
    private byte[] pack(MixFile mix)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        mix.write(data);return data.toByteArray();
    }
    private MixFile read(byte[] data,File folder)throws IOException{
        return MixFile.read(new ByteArrayInputStream(data),folder,Long.MAX_VALUE);
    }
    @Test public void editableRoundTrip()throws Exception{
        MixFile original=project();
        MixFile m=read(pack(original),temp.newFolder());
        assertEquals(2,m.files.size());assertEquals(3,m.layers.size());
        for(int i=0;i<2;i++){
            File source=original.files.get(i),copy=m.files.get(i);
            assertNotEquals(source,copy);
            assertArrayEquals(Files.readAllBytes(source.toPath()),Files.readAllBytes(copy.toPath()));
        }
        assertEquals(m.layers.get(0).file,m.layers.get(2).file);
        assertEquals(original.title,m.title);
        assertTrue(m.click);assertEquals(117,m.bpm);assertEquals(3,m.voice);
        assertEquals(5,m.beats);assertEquals(17,m.mask);assertEquals(-37,m.anchor);
        assertEquals(3,m.division);assertEquals(63,m.volume);
        Timeline.Take t=m.layers.get(0);
        assertEquals(-75,t.offset);assertEquals(110,t.gain);assertEquals(-37,t.pan);
        assertEquals("",t.timingPair);assertEquals(OverdubTiming.UNKNOWN,t.measured);
        assertTrue(m.layers.get(1).muted);assertEquals(120,m.layers.get(1).offset);
        assertEquals(2,m.notes.size());assertEquals(-1,m.notes.get(0).source);
        assertEquals(1,m.notes.get(1).source);assertEquals("5h7",m.notes.get(1).body);
        try(Timeline before=new Timeline(original.layers);Timeline after=new Timeline(m.layers)){
            ByteArrayOutputStream x=new ByteArrayOutputStream(),y=new ByteArrayOutputStream();
            before.export(x);after.export(y);assertArrayEquals(x.toByteArray(),y.toByteArray());
        }
    }
    @Test public void repeatImportAndNotesOmitted()throws Exception{
        MixFile source=project();source.notes.clear();
        byte[] packed=pack(source);File dest=temp.newFolder();
        MixFile a=read(packed,dest),b=read(packed,dest);
        assertEquals(0,b.notes.size());assertEquals(4,dest.list().length);
        assertTrue(Collections.disjoint(a.files,b.files));
    }
    @Test public void badOrTruncatedFilesLeaveExistingRecordingsAlone()throws Exception{
        byte[] data=pack(project());
        File dir=temp.newFolder(),existing=new File(dir,"original.pcm");
        Files.write(existing.toPath(),new byte[]{1,2});
        for(int size:new int[]{0,6,data.length/2,data.length-4}){
            assertThrows(IOException.class,()->read(Arrays.copyOf(data,size),dir));
        }
        data[data.length-6]^=64;
        assertThrows(IOException.class,()->read(data,dir));
        assertArrayEquals(new String[]{"original.pcm"},dir.list());
        assertArrayEquals(new byte[]{1,2},Files.readAllBytes(existing.toPath()));
    }
    @Test public void malformedSettingsAndInsufficientStorageAreRejected()throws Exception{
        MixFile mix=project();File dir=temp.newFolder();
        assertThrows(IOException.class,()->MixFile.read(new ByteArrayInputStream(pack(mix)),dir,1000));
        mix.layers.get(0).pan=101;
        assertThrows(IOException.class,()->read(pack(mix),dir));
        mix.layers.get(0).pan=0;
        mix.notes.add(new MixFile.Note("bad","",2,3));
        assertThrows(IOException.class,()->read(pack(mix),dir));
        assertEquals(0,dir.list().length);
    }
}
