package dev.titor.toolkit;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PinsTest {
    @Test public void defaultsAndDamagedPrefs(){
        Pins p=new Pins("oops,11,-1",true);
        assertEquals("0,1,2,3",p.encode());
        assertEquals("3,1,2,8",new Pins("3,1,1,2,8,7",true).encode());
    }
    @Test public void replaceSwapRemoveAndRestore(){
        Pins p=new Pins("",true);
        p.put(1,5);p.put(0,5);
        assertEquals("5,0,2,3",p.encode());
        p.remove(1);p.put(3,8);
        Pins restored=new Pins(p.encode(),false);
        assertEquals("5,2,3,8",restored.encode());
        assertFalse(restored.labels);
        for(int i=0;i<5;i++)restored.remove(0);
        assertEquals(1,restored.size());
        restored.reset();assertEquals("0,1,2,3",restored.encode());assertTrue(restored.labels);
    }
    @Test public void everyToolAccessible(){
        Pins p=new Pins("",true);
        for(int i=0;i<4;i++)for(int id=0;id<Pins.COUNT;id++){
            p.put(i,id);assertEquals(id,p.get(i));
            Set<Integer> tools=new HashSet<>(p.others());
            for(int j=0;j<p.size();j++)assertTrue(tools.add(p.get(j)));
            assertEquals(Pins.COUNT,tools.size());
        }
    }
}