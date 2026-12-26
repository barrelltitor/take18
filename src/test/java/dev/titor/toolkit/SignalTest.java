package dev.titor.toolkit;

import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SignalTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void instrumentAccents(){
        for(int v=7;v<Signal.VOICES.length;v++){
            Signal.Clock c=new Signal.Clock();
            int[] peaks=new int[3];
            for(int i=0;i<36000;i++){
                int a=Math.abs(c.tick(120,4,2,v,1));
                peaks[i/12000]=Math.max(peaks[i/12000],a);
                if(i%12000==11999)assertTrue(a<300);
            }
            assertTrue(peaks[0]>peaks[2]&&peaks[2]>peaks[1]&&peaks[1]>3000);
        }
    }
    @Test public void groovePatterns(){
        Set<Integer> sounds=new HashSet<>();
        for(int v=7;v<Signal.VOICES.length;v++){
            Signal.Clock c=new Signal.Clock();
            int[] bar=new int[28800*4];
            for(int i=0;i<bar.length;i++)bar[i]=c.tick(100,4,1,v,1);
            assertTrue(Signal.VOICES[v],sounds.add(Arrays.hashCode(bar)));
            c.reset();
            for(int value:bar)assertEquals(value,c.tick(100,4,1,v,1));
        }
        assertEquals("Piano",Signal.VOICES[8]);
        assertEquals("Drum",Signal.VOICES[7]);
    }
    @Test public void fastSubdivisions(){
        for(int v=7;v<Signal.VOICES.length;v++){
            Signal.Clock c=new Signal.Clock();
            int peak=0;
            for(int i=0;i<48000;i++){
                int level=Math.abs(c.tick(260,5,4,v,5));
                assertTrue(level<=26500);
                peak=Math.max(peak,level);
                if(i==2769)assertTrue(level<300);
            }
            assertTrue(peak>10000);
        }
    }
    @Test public void reentrantTargets(){
        int[] uke={67,60,64,69};
        assertEquals(67,Signal.nearest(66.8,uke));
        assertEquals(60,Signal.nearest(60.2,uke));
        assertEquals("E♭2",Signal.name(39,true));
    }
    @Test public void tuning(){
        assertEquals(40,Signal.nearest(41.8,new int[]{40,45,50}));
        assertEquals(45,Signal.nearest(43.2,new int[]{40,45,50}));
        assertEquals("B1",Signal.name(35,false));assertEquals("E♭2",Signal.name(39,true));
        assertEquals(40.07,Signal.follow(40,40.2),.001);assertEquals(41,Signal.follow(40,41),0);
        assertEquals(69,Signal.note(442,442),0);
    }
    @Test public void changingDivisionDoesNotJumpBeats(){
        Signal.Clock c=new Signal.Clock();
        for(int i=0;i<120000;i++){
            int division=i<30100?1:i<62000?4:i<88000?3:2;
            int hit=c.tick(120,4,division,0,1);
            // Once the new division takes effect, clicks land on the new grid.
            if(i==36020)assertEquals(0,hit);
            if(i==54020||i==80020||i==108020)assertNotEquals(0,hit);
            // 120 BPM is one beat per 24000 samples, regardless of subdivision.
            if(i%24000>1)assertEquals("frame "+i,(i/24000)%4,c.beat());
        }
    }
    @Test public void clockDoesNotDrift(){
        Signal.Clock c=new Signal.Clock();
        int last=0,count=0;
        for(int i=0;i<Signal.RATE*60;i++){
            c.tick(137,4,3,0,1);
            int b=c.beat();
            if(last!=b){
                count++;assertEquals((count*Signal.RATE*60L+136)/137,i);last=b;
            }
        }
        assertEquals(136,count);
    }
    @Test public void exactDownbeatsAndMeterChange(){
        Signal.Clock c=new Signal.Clock();
        for(int frame=0;frame<144000;frame++){
            int beat=frame/24000;
            c.tick(120,frame<79000?4:3,frame<79000?3:2,0,1);
            // Finish beat four, then start a fresh three-beat measure.
            assertEquals(beat<4?beat:beat-4,c.beat());
            assertEquals(beat>=4,c.silent(1));
        }
    }

    @Test public void seekingToFractionalClickStillPlaysIt(){
        int bpm=137,div=3,beats=5,rate=bpm*div;
        int[] reference=new int[220000];
        Signal.Clock c=new Signal.Clock();
        for(int i=0;i<reference.length;i++)reference[i]=c.tick(bpm,beats,div,2,1);
        for(int tick=0;tick<30;tick++){
            long hit=(tick*60L*Signal.RATE+rate-1)/rate;
            for(int lead:new int[]{0,121}){
                long anchor=11771;
                Signal.Monitor monitor=new Signal.Monitor(bpm,beats,div,2,1,80,anchor);
                c.align(anchor+hit-lead,monitor);
                for(int i=0;i<800;i++){
                    int actual=c.tick(bpm,beats,div,2,1);
                    if(i>=lead)assertEquals(reference[(int)hit+i-lead],actual);
                }
            }
        }
        // A distant seek and an offset beyond the current playhead both keep phase.
        for(long frame:new long[]{10_000_000_000L,12345}){
            long base=frame+(frame>12345?-1:1)*60L*Signal.RATE*beats;
            Signal.Monitor m=new Signal.Monitor(bpm,beats,div,2,1,80,base);
            c.align(frame,m);
            for(int i=0;i<800;i++)assertEquals(reference[i],c.tick(bpm,beats,div,2,1));
        }
    }

    @Test public void samplesAreBounded(){
        for(int v=0;v<7;v++){
            Signal.Clock c=new Signal.Clock();int peak=0;
            for(int i=0;i<10000;i++){
                int s=c.tick(100,4,1,v,1);
                peak=Math.max(peak,Math.abs(s));
                if(i>=4800)assertEquals(0,s);
            }
            assertTrue(peak>10000&&peak<26000);
        }
    }
    private Timeline.Take tone()throws Exception{
        File file=temp.newFile();
        try(FileOutputStream out=new FileOutputStream(file)){
            for(int n=0;n<960;n++){out.write(n);out.write(n>>8);}
        }
        Timeline.Take t=new Timeline.Take(file);t.gain=100;return t;
    }
    @Test public void nudge()throws Exception{
        Timeline.Take t=tone();short[] data=new short[480];
        t.offset=1;
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            m.read(0,data);assertEquals(0,data[47]);assertEquals(1,data[49]);
            m.read(480,data);assertEquals(432,data[0]);assertEquals(1008,m.end);
        }
        t.offset=-1;
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            m.read(0,data);assertEquals(48,data[0]);assertEquals(912,m.end);
        }
        assertEquals(1920,t.file.length());
    }
    @Test public void liveTimingFollowsBothDirectionsAndReset()throws Exception{
        Timeline.Take fixed=tone(),moving=tone();
        short[] out=new short[480];
        try(Timeline m=new Timeline(Arrays.asList(fixed,moving))){
            assertTrue(m.readLive(0,out));
            moving.offset=1;
            assertTrue(m.readLive(480,out));
            assertEquals(960,out[0]); // previous position at the start of the fade
            assertEquals(720+672,out[240]); // only one layer moved
            assertEquals(1008,m.end);
            assertTrue(m.readLive(960,out));
            assertEquals(959,out[47]);assertEquals(0,out[48]);
            moving.offset=20; // extend the mix even at its old end
            assertTrue(m.readLive(1440,out));assertEquals(720,out[240]);
            moving.offset=0;
            assertFalse(m.readLive(1920,out));
            assertEquals(960,m.end);
        }
        moving.offset=5;
        try(Timeline m=new Timeline(Collections.singletonList(moving))){
            m.readLive(0,out);
            moving.offset=-1;
            m.readLive(480,out);
            assertEquals(240,out[0]);assertEquals(768,out[240]);
            assertEquals(912,m.end);assertEquals(0,out[432]);
        }
    }
    @Test public void liveDragAcrossSilenceAndReset()throws Exception{
        Timeline.Take t=tone();short[] out=new short[480];
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            m.readLive(0,out);
            t.offset=40;
            assertTrue(m.readLive(480,out));
            assertEquals(480,out[0]);assertEquals(0,out[200]);
            t.offset=0;
            assertFalse(m.readLive(2880,out));
            assertEquals(960,m.end);
        }
        t.offset=3;
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            m.readLive(0,out);t.offset=0;
            assertTrue(m.readLive(480,out));
            assertEquals(336,out[0]);assertEquals(720,out[240]);
            assertFalse(m.readLive(960,out));
        }
    }
    @Test public void nonLiveMixUsesSnapshot()throws Exception{
        Timeline.Take t=tone();
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            t.offset=20;
            short[] out=new short[480];m.read(480,out);
            assertEquals(720,out[240]);assertEquals(960,m.end);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();m.export(bytes);
            assertEquals(1964,bytes.size());
        }
    }
    @Test public void livePanAndExactRepeat()throws Exception{
        Timeline.Take t=tone();t.offset=-1;
        short[] out=new short[960];
        try(Timeline m=new Timeline(Collections.singletonList(t))){
            t.pan=100;
            assertEquals(480,m.playbackFrames(0,out));
            assertEquals(0,out[104]);assertEquals(100,out[105]);
            t.pan=-100;
            assertEquals(432,m.playbackFrames(480,out));
            assertEquals(580,out[104]);assertEquals(0,out[105]);
            assertEquals(0,m.playbackFrames(912,out));
            t.pan=30;
            assertEquals(480,m.playbackFrames(0,out));
            assertEquals(70,out[104]);assertEquals(100,out[105]);
            t.pan=0;
            m.playbackFrames(480,out);
            assertEquals(580,out[104]);assertEquals(580,out[105]);
        }
    }
    @Test public void stereoExport()throws Exception{
        Timeline.Take a=tone(),b=tone();a.pan=-100;b.pan=100;b.gain=50;
        try(Timeline m=new Timeline(Arrays.asList(a,b))){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();m.export(bytes);
            java.nio.ByteBuffer wav=java.nio.ByteBuffer.wrap(bytes.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            assertEquals(2,wav.getShort(22));assertEquals(4,wav.getShort(32));
            assertEquals(192000,wav.getInt(28));assertEquals(3840,wav.getInt(40));
            assertEquals(3884,wav.capacity());
            assertEquals(200,wav.getShort(844));assertEquals(100,wav.getShort(846));
        }
    }
    @Test public void mixAndExport()throws Exception{
        Timeline.Take a=tone(),b=tone(),c=tone();c.muted=true;b.gain=50;
        try(Timeline m=new Timeline(Arrays.asList(a,b,c))){
            short[] samples=new short[480];m.read(0,samples);assertEquals(300,samples[200]);
            ByteArrayOutputStream out=new ByteArrayOutputStream();m.export(out);
            byte[] wave=out.toByteArray();assertEquals(1964,wave.length);
            assertEquals("RIFF",new String(wave,0,4));assertEquals("data",new String(wave,36,4));
            assertEquals(16,wave[34]);assertEquals(1,wave[22]);assertEquals(300,(wave[444]&255)+(wave[445]<<8));
        }
    }
}
