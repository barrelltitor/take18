package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import java.util.zip.GZIPInputStream;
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
        m.notes.add(new MixFile.Note("Lyrics","verse one",NoteKind.LYRICS,-1));
        m.notes.add(new MixFile.Note("Riff","5h7",NoteKind.CHORDS_TAB,1));
        return m;
    }
    private byte[] pack(MixFile mix)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        mix.write(data);return data.toByteArray();
    }
    private MixFile read(byte[] data,File folder)throws IOException{
        return MixFile.read(new ByteArrayInputStream(data),folder,Long.MAX_VALUE);
    }
    private long version(byte[] packed)throws IOException{
        try(DataInputStream data=new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(packed)))){
            return data.readLong();
        }
    }
    @Test public void metadataAndRawTakesSurviveSharingAndSimpleMixesStayCompatible()throws Exception{
        MixFile m=project();
        assertEquals(0x4d544d4958000001L,version(pack(m)));
        m.division=8;
        assertEquals(0x4d544d4958000002L,version(pack(m)));
        assertEquals(8,read(pack(m),temp.newFolder()).division);
        m.division=1;
        Timeline.Take t=m.layers.get(0);
        t.name="Bridge · stânga";t.instrument="Guitar";t.noise=2;
        Timeline.toggleSolo(m.layers,t);
        m.layers.get(2).name="Another layer";m.layers.get(2).instrument="Bass";
        byte[] packed=pack(m);
        assertEquals(0x4d544d4958000002L,version(packed));
        MixFile imported=read(packed,temp.newFolder());
        Timeline.Take actual=imported.layers.get(0);
        assertEquals(t.name,actual.name);assertEquals(t.instrument,actual.instrument);
        assertEquals(2,actual.noise);assertTrue(actual.solo);assertEquals(-75,actual.offset);
        assertArrayEquals(Files.readAllBytes(t.file.toPath()),Files.readAllBytes(actual.file.toPath()));
        assertEquals("Another layer",imported.layers.get(2).name);
        assertSame(actual.file,imported.layers.get(2).file);
        assertFalse(imported.layers.get(2).solo);assertTrue(imported.layers.get(1).muted);
        assertEquals(2,imported.notes.size());
    }
    @Test public void filterDoesNotChangeTheSoloSelectionOrOrder()throws Exception{
        MixFile m=project();
        Timeline.Take a=m.layers.get(0),b=m.layers.get(1),c=m.layers.get(2);
        a.instrument="Piano";b.instrument="piano";c.instrument="";
        Timeline.toggleSolo(m.layers,a);c.muted=false;
        assertEquals(Arrays.asList("","Piano"),LayerTags.instruments(m.layers));
        assertTrue(LayerTags.matches(a,"piano"));assertTrue(LayerTags.matches(b,"Piano"));
        assertTrue(LayerTags.matches(c,null));assertTrue(LayerTags.matches(c,""));
        assertFalse(LayerTags.matches(c,"Piano"));
        assertTrue(a.solo);assertTrue(c.included());assertFalse(c.solo);assertTrue(b.muted);
        assertEquals(Arrays.asList(a,b,c),m.layers);
        assertEquals("Lead",LayerTags.clean(" Lead\n",48));
        assertEquals("AB",LayerTags.clean("AB🎵",3));
    }
    @Test public void sharingAfterAnUnmuteKeepsBothTracksInPlainAndExtendedMixes()throws Exception{
        MixFile m=project();
        Timeline.toggleSolo(m.layers,m.layers.get(0));
        m.layers.get(1).muted=false;
        for(int v=1;v<=2;v++){
            if(v==2)m.layers.get(0).instrument="Guitar";
            byte[] data=pack(m);
            assertEquals(0x4d544d4958000000L+v,version(data));
            MixFile opened=read(data,temp.newFolder());
            assertTrue(opened.layers.get(0).included());assertTrue(opened.layers.get(1).included());
            assertTrue(opened.layers.get(2).muted);
            try(Timeline before=new Timeline(m.layers);Timeline after=new Timeline(opened.layers)){
                ByteArrayOutputStream x=new ByteArrayOutputStream(),y=new ByteArrayOutputStream();
                before.export(x);after.export(y);assertArrayEquals(x.toByteArray(),y.toByteArray());
            }
        }
    }
    @Test public void invalidNoiseAndUnsupportedDivisionsAreRejected()throws Exception{
        MixFile m=project();
        m.layers.get(2).noise=4;
        assertThrows(IOException.class,()->pack(m));
        m.layers.get(2).noise=0;m.division=9;
        File dest=temp.newFolder();
        assertThrows(IOException.class,()->read(pack(m),dest));
        assertEquals(0,dest.list().length);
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
        assertSame(NoteKind.LYRICS,m.notes.get(0).kind);
        assertSame(NoteKind.CHORDS_TAB,m.notes.get(1).kind);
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
        mix.notes.add(new MixFile.Note("bad","",NoteKind.CHORDS_TAB,3));
        assertThrows(IOException.class,()->read(pack(mix),dir));
        assertEquals(0,dir.list().length);
    }

    // Write the original v1 layout independently of the current writer.
    private byte[] oldMix(int trackKind)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(new GZIPOutputStream(data))){
            out.writeLong(0x4d544d4958000001L);out.writeUTF("Old mix");
            for(int v:new int[]{100,4,1,0,1,75,0})out.writeInt(v);
            out.writeBoolean(false);
            out.writeInt(1);out.writeInt(1); // one file, one layer
            out.writeInt(0);out.writeInt(0);out.writeInt(90);out.writeInt(0);out.writeBoolean(false);
            out.writeInt(2);
            for(int i=0;i<2;i++){
                out.writeInt(i==0?2:trackKind);out.writeInt(i-1);
                for(String part:new String[]{"Intro",i==0?"  A    B  ":"e|--0---|\nB|----2-|"}){
                    byte[] bytes=part.getBytes(StandardCharsets.UTF_8);
                    out.writeInt(bytes.length);out.write(bytes);
                }
            }
            out.writeLong(2);out.writeShort(0);
        }
        return data.toByteArray();
    }

    @Test public void oldRiffsAndChordsShareATypeWithoutCombiningTheirTextOrLinks()throws Exception{
        MixFile imported=read(oldMix(3),temp.newFolder());
        MixFile shared=read(pack(imported),temp.newFolder());
        for(MixFile mix:Arrays.asList(imported,shared)){
            assertEquals(2,mix.notes.size());
            MixFile.Note chord=mix.notes.get(0),tab=mix.notes.get(1);
            assertSame(NoteKind.CHORDS_TAB,chord.kind);
            assertSame(chord.kind,tab.kind);
            assertEquals(2,tab.kind.id);
            assertEquals("Intro",chord.title);assertEquals("Intro",tab.title);
            assertEquals("  A    B  ",chord.body);assertEquals(-1,chord.source);
            assertEquals("e|--0---|\nB|----2-|",tab.body);assertEquals(0,tab.source);
        }
    }

    @Test public void invalidNoteKindsCannotBecomeTabs()throws Exception{
        File dir=temp.newFolder();
        for(int id:new int[]{-1,4,Integer.MAX_VALUE}){
            assertThrows(IOException.class,()->read(oldMix(id),dir));
        }
        assertEquals(0,dir.list().length);
    }

    @Test public void writingTypesKeepStableIdsAndSearchAliases(){
        assertEquals(3,NoteKind.values().length);
        assertSame(NoteKind.NOTE,NoteKind.fromId(0));
        assertSame(NoteKind.LYRICS,NoteKind.fromId(1));
        assertSame(NoteKind.CHORDS_TAB,NoteKind.fromId(2));
        assertSame(NoteKind.CHORDS_TAB,NoteKind.fromId(3));
        String terms=NoteKind.CHORDS_TAB.searchTerms().toLowerCase(Locale.ROOT);
        for(String word:new String[]{"chords","tab","tabs","riff"})assertTrue(terms.contains(word));
    }
}
