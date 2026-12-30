package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class TimelineTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    private Timeline.Take recording(int length)throws IOException{
        File file=temp.newFile();
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
            for(int i=0;i<length;i++){
                int x=sample(i);
                out.write(x);out.write(x>>8);
            }
        }
        Timeline.Take t=new Timeline.Take(file);t.gain=100;return t;
    }
    private int sample(int index){return (index*37)%21001-10500;}

    @Test public void soloThenUnmuteOneWhilePlayingThenReleaseAll()throws Exception{
        Timeline.Take a=recording(4000),b=recording(7200),c=recording(9900);
        // Even a previously muted layer comes back when the active Solo is tapped again.
        c.muted=true;
        List<Timeline.Take> layers=Arrays.asList(a,b,c);
        short[] out=new short[Timeline.BLOCK];
        try(Timeline m=new Timeline(layers,true)){
            m.readLive(0,out);
            Timeline.toggleSolo(layers,a);
            assertTrue(a.solo);assertFalse(a.muted);assertTrue(b.muted);assertTrue(c.muted);
            assertEquals(4000,Timeline.duration(layers,true));
            m.readLive(480,out);
            assertEquals(2*sample(480),out[0]); // previous block fades out
            assertEquals(4000,m.end);assertEquals(sample(780),out[300]);
            b.muted=false;
            assertFalse(b.solo);assertTrue(a.solo);assertTrue(c.muted);
            assertEquals(7200,Timeline.duration(layers,true));
            m.readLive(960,out);
            assertEquals(7200,m.end);assertEquals(sample(1260)*2,out[300]);
            try(Timeline copy=new Timeline(layers)){
                Timeline.toggleSolo(layers,a);
                for(Timeline.Take t:layers){assertFalse(t.solo);assertFalse(t.muted);}
                // A recording or export that already started keeps its original mix.
                copy.read(2000,out);assertEquals(sample(2300)*2,out[300]);
                assertEquals(7200,copy.end);
            }
            m.readLive(1440,out);
            assertEquals(9900,m.end);
            assertEquals(Timeline.limit(3*sample(1740)),out[300]);
        }
    }

    @Test public void anotherSoloSwitchesToOneTrackEvenWhenFilesAreShared()throws Exception{
        Timeline.Take a=recording(4000),b=new Timeline.Take(a.file),c=recording(9000);
        List<Timeline.Take> layers=Arrays.asList(a,b,c);
        a.muted=true;
        Timeline.toggleSolo(layers,a);
        assertTrue(a.included());assertFalse(b.included());assertFalse(c.included());
        b.muted=false;
        Timeline.toggleSolo(layers,c);
        assertFalse(a.solo);assertFalse(b.solo);assertTrue(c.solo);
        assertTrue(a.muted);assertTrue(b.muted);assertFalse(c.muted);
        c.muted=true;
        assertEquals(0,Timeline.duration(layers,true));
        Timeline.toggleSolo(layers,c);
        for(Timeline.Take t:layers){assertTrue(t.included());assertFalse(t.solo);}
    }

    @Test public void legacySoloMasksBecomeOrdinaryMutes()throws Exception{
        Timeline.Take a=recording(4000),b=recording(7200),c=recording(9900);
        List<Timeline.Take> layers=Arrays.asList(a,b,c);
        a.muted=true;c.muted=true;
        BitSet selected=new BitSet();
        Timeline.restoreLegacySolos(layers,selected);
        assertTrue(a.muted);assertTrue(b.included());assertTrue(c.muted);
        selected.set(0);selected.set(2);
        Timeline.restoreLegacySolos(layers,selected);
        assertTrue(a.included());assertTrue(b.muted);assertTrue(c.included());
        assertFalse(a.solo||b.solo||c.solo);
        selected.clear(2);
        Timeline.restoreLegacySolos(layers,selected);
        assertTrue(a.solo);assertTrue(a.included());assertTrue(b.muted);assertTrue(c.muted);
        Timeline.unmuteAll(layers);
        for(Timeline.Take t:layers){
            assertTrue(t.included());assertFalse(t.solo);
        }
    }

    @Test public void repeatAtPartialBlockAndCrossReadWindows()throws Exception{
        Timeline.Take t=recording(31761);t.offset=-3;
        short[] stereo=new short[Timeline.BLOCK*2];
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            for(int pass=0;pass<3;pass++){
                int frame=0,n;
                while((n=m.playbackFrames(frame,stereo))>0){
                    for(int i=0;i<n;i++){
                        assertEquals(sample(frame+i+144),stereo[2*i]);
                        assertEquals(stereo[2*i],stereo[2*i+1]);
                    }
                    frame+=n;
                }
                assertEquals(31761-144,frame);
            }
        }
    }

    @Test public void silentGainThenLiveChangesAndLargeSeeks()throws Exception{
        Timeline.Take t=recording(96000);t.gain=0;
        short[] out=new short[960];
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            assertEquals(480,m.playbackFrames(48000,out));
            assertArrayEquals(new short[960],out);
            t.gain=100;
            for(int offset:new int[]{0,900,-900,5,-12,0}){
                t.offset=offset;
                assertEquals(480,m.playbackFrames(48480,out));
                for(int j=192;j<480;j++)assertEquals(sample(48480+j-offset*48),out[j*2]);
            }
        }
    }

    @Test public void shorteningLayerRetainsOnlyTheAvailableFade()throws Exception{
        short[] out=new short[960];
        Timeline.Take t=recording(960);
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            m.playbackFrames(0,out);
            t.offset=-9; // new tail is 48 frames, old one can fade for the full 192
            assertEquals(192,m.playbackFrames(480,out));
            assertEquals(sample(480),out[0]);
            assertEquals(sample(576)/2,out[192]);
            assertEquals(0,m.playbackFrames(672,out));
        }
        t=recording(527);
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            m.playbackFrames(0,out);
            t.offset=-10;
            assertEquals(47,m.playbackFrames(480,out));
            assertEquals(0,m.playbackFrames(527,out));
        }
    }

    @Test public void liveRemovalFadesOnlySelectedLayerAndKeepsCursor()throws Exception{
        Timeline.Take a=recording(4000),b=recording(9000);
        a.pan=-100;b.pan=100;
        short[] out=new short[960];
        try(Timeline m=new Timeline(Arrays.asList(a,b))){
            assertEquals(480,m.playbackFrames(0,out));
            b.removed=true;
            assertEquals(480,m.playbackFrames(480,out));
            assertEquals(4000,m.end);
            assertEquals(sample(480),out[1]);
            assertEquals(sample(576)/2,out[193]);
            for(int j=0;j<480;j++){
                assertEquals(sample(480+j),out[j*2]);
                if(j>=192)assertEquals(0,out[j*2+1]);
            }
            for(int frame:new int[]{960,0,480}){
                assertEquals(480,m.playbackFrames(frame,out));
                assertEquals(sample(frame),out[0]);assertEquals(0,out[1]);
            }
        }
        assertEquals(9000,b.frames());
    }
    @Test public void removingLastLayerEndsEvenOnRepeat()throws Exception{
        Timeline.Take a=recording(3000);
        short[] out=new short[960];
        try(Timeline m=new Timeline(Collections.singletonList(a))){
            m.playbackFrames(0,out);a.removed=true;
            assertEquals(192,m.playbackFrames(480,out));
            assertEquals(0,m.end);
            assertEquals(0,m.playbackFrames(672,out));
            assertEquals(0,m.playbackFrames(0,out));
        }
    }
    @Test public void removingOneCopyKeepsOtherCopyOfSameRecording()throws Exception{
        Timeline.Take a=recording(2000),copy=new Timeline.Take(a.file);
        copy.gain=100;
        short[] out=new short[960];
        try(Timeline m=new Timeline(Arrays.asList(a,copy))){
            m.playbackFrames(0,out);a.removed=true;
            m.playbackFrames(480,out);
            assertEquals(sample(800),out[640]);
            assertEquals(2000,m.end);
        }
    }

    @Test public void liveMuteAndUnmuteEvenForAnInitiallyMutedTake()throws Exception{
        Timeline.Take a=recording(4000),b=recording(11000);
        a.pan=-100;b.pan=100;b.muted=true;
        short[] out=new short[Timeline.BLOCK*2];
        try(Timeline m=new Timeline(Arrays.asList(a,b),true)){
            assertEquals(4000,m.end);
            m.playbackFrames(0,out);
            assertEquals(0,out[401]);
            b.muted=false;a.muted=true;
            m.playbackFrames(480,out);
            assertEquals(11000,m.end);
            assertEquals(sample(480),out[0]);assertEquals(0,out[1]);
            assertEquals(sample(576)/2,out[192]);assertEquals(sample(576)/2,out[193]);
            assertEquals(0,out[400]);assertEquals(sample(680),out[401]);
            b.muted=true;
            m.playbackFrames(960,out);
            assertEquals(480,m.playbackFrames(1440,out));
            assertArrayEquals(new short[out.length],out);
            a.muted=false;
            m.playbackFrames(1920,out);
            assertEquals(4000,m.end);
            assertEquals(sample(2120),out[400]);assertEquals(0,out[401]);
        }
    }

    @Test public void changingLevelsRampsAndExportKeepsItsSnapshot()throws Exception{
        Timeline.Take a=recording(3000),b=recording(9000);
        b.muted=true;
        List<Timeline.Take> tracks=Arrays.asList(a,b);
        short[] out=new short[Timeline.BLOCK*2];
        try(Timeline playback=new Timeline(tracks,true);Timeline fixed=new Timeline(tracks)){
            playback.playbackFrames(0,out);
            a.pan=100;a.gain=50;
            playback.playbackFrames(480,out);
            assertEquals(sample(480),out[0]);assertEquals(sample(480),out[1]);
            assertEquals(sample(504)/2,out[48]);assertEquals(sample(504)*3/4,out[49]);
            assertEquals(0,out[96]);assertEquals(sample(528)/2,out[97]);
            a.muted=true;b.muted=false;
            fixed.read(480,out);
            assertEquals(sample(500),out[40]);assertEquals(sample(500),out[41]);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();fixed.export(bytes);
            assertEquals(44+3000*2,bytes.size());
            assertEquals(1,bytes.toByteArray()[22]);
        }
    }
}
