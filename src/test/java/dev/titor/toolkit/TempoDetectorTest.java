package dev.titor.toolkit;

import java.io.*;
import java.util.Random;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class TempoDetectorTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();

    private File take(int bpm,int seconds,int lead,int jitter)throws IOException{
        File file=temp.newFile();
        Random random=new Random(31);
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
            int hit=lead,beat=0,start=-999999;
            for(int i=0;i<Signal.RATE*seconds;i++){
                if(i==hit){
                    start=i;
                    hit=lead+(int)Math.round(++beat*60.0*Signal.RATE/bpm)+random.nextInt(2*jitter+1)-jitter;
                }
                int t=i-start;
                int value=(int)(t<7200?22000*Math.sin(.033*t)*Math.exp(-t/1500.0):0);
                value+=random.nextInt(241)-120;
                out.write(value);out.write(value>>8);
            }
        }
        return file;
    }
    @Test public void regularPulsesAndLeadIn()throws Exception{
        for(int bpm:new int[]{44,65,90,112,123,137,180,215,252}){
            File file=take(bpm,12,14400,0);
            TempoDetector.Result r=TempoDetector.detect(file);
            assertNotNull("BPM "+bpm,r);
            assertEquals(bpm,r.bpm);
            double beat=60000.0/bpm;
            assertEquals(0,Math.IEEEremainder(r.beatMs-300,beat),10);
            assertEquals(12*Signal.RATE*2,file.length());
        }
    }
    @Test public void slightlyUnevenAttacks()throws Exception{
        TempoDetector.Result r=TempoDetector.detect(take(103,14,7000,240));
        assertNotNull(r);assertEquals(103,r.bpm,1);
    }
    @Test public void insufficientDataOrNoRhythm()throws Exception{
        assertNull(TempoDetector.detect(take(120,1,100,0)));
        assertNull(TempoDetector.detect(take(60,4,Signal.RATE*3,0)));
        File file=temp.newFile();
        try(RandomAccessFile f=new RandomAccessFile(file,"rw")){
            f.setLength(8*Signal.RATE*2);
            assertNull(TempoDetector.detect(file));
            byte[] noise=new byte[8*Signal.RATE*2];new Random(44).nextBytes(noise);
            f.write(noise);
            assertNull(TempoDetector.detect(file));
        }
    }
    @Test public void liveClickStartsOnGridAfterToggleOrLoop(){
        Signal.Clock pulse=new Signal.Clock();
        for(long anchor:new long[]{14400,-9600,0}){
            Signal.Monitor grid=new Signal.Monitor(120,4,1,0,1,80,anchor);
            for(long frame:new long[]{0,9600,60000,0}){
                pulse.align(frame,grid);
                long until=Math.floorMod(anchor-frame,24000L);
                int first=-1;
                for(int i=0;i<=until+5;i++)if(pulse.tick(120,4,1,0,1)!=0&&first<0)first=i;
                assertTrue("first "+first+" wait "+until,first>=until&&first<=until+3);
            }
        }
    }
}
