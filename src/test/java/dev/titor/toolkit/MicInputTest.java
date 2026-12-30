package dev.titor.toolkit;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static android.media.AudioDeviceInfo.*;
import static dev.titor.toolkit.MicInput.*;
import static org.junit.Assert.*;

public class MicInputTest {
    private static Port phone(int id,String address){return new Port(id,TYPE_BUILTIN_MIC,address,"Phone");}
    private final Port wired=new Port(20,TYPE_WIRED_HEADSET,"","Wired");
    private final Port usb=new Port(21,TYPE_USB_HEADSET,"","USB interface");
    private final Port bottom=phone(4,"bottom"),back=phone(7,"back"),top=phone(9,"top");

    @Test public void exactPhoneRouteIsNotTheFirstMicOrTheHeadset()throws IOException{
        List<Port> devices=Arrays.asList(wired,bottom,back,top,usb);
        List<MicInput> menu=choices(devices,true);
        assertEquals(7,menu.size());
        assertSame(AUTO,menu.get(0));
        assertEquals(-1,AUTO.preferredId(devices));
        assertTrue(AUTO.accepts(20,TYPE_WIRED_HEADSET));
        assertEquals(4,PHONE.preferredId(devices));
        assertFalse(PHONE.accepts(20,TYPE_WIRED_HEADSET));
        assertTrue(PHONE.accepts(9,TYPE_BUILTIN_MIC));
        assertEquals("Bottom",menu.get(2).label);
        assertEquals("Back",menu.get(3).label);
        assertEquals("Top",menu.get(4).label);
        MicInput chosen=menu.get(4);
        assertEquals(9,chosen.preferredId(devices));
        assertTrue(chosen.accepts(9,TYPE_BUILTIN_MIC));
        assertFalse(chosen.accepts(7,TYPE_BUILTIN_MIC));
        assertFalse(chosen.accepts(9,TYPE_WIRED_HEADSET));
        assertEquals("Top",chosen.routeName(top,false));
        assertEquals(20,menu.get(5).preferredId(devices));
        assertEquals(21,menu.get(6).preferredId(devices));
        assertFalse(menu.get(5).accepts(21,TYPE_USB_HEADSET));
        assertThrows(IOException.class,()->chosen.preferredId(Arrays.asList(bottom,back,wired)));
    }

    @Test public void selectionSurvivesReorderingAndRenumberingButNotAReplacement()throws IOException{
        MicInput original=choices(Arrays.asList(bottom,back),true).get(3);
        List<Port> fresh=Arrays.asList(phone(80,"back"),phone(7,"bottom"));
        MicInput selected=restore(choices(fresh,true),original.key);
        assertEquals(80,original.preferredId(fresh));
        assertTrue(selected.matches(original));
        assertEquals(80,selected.preferredId(fresh));
        assertTrue(selected.accepts(80,TYPE_BUILTIN_MIC));
        assertFalse(selected.accepts(7,TYPE_BUILTIN_MIC));
        assertSame(PHONE,restore(choices(Arrays.asList(top,bottom),true),original.key));
        assertSame(PHONE,restore(choices(fresh,true),""));
        assertSame(PHONE,restore(choices(fresh,true),"unknown"));
        assertThrows(IOException.class,()->original.preferredId(Arrays.asList(phone(7,"bottom"),wired)));
    }

    @Test public void combinedPortOnlyAppearsWhenAdvertised(){
        List<MicInput> menu=choices(Arrays.asList(bottom,back,phone(12,"both")),true);
        assertEquals(5,menu.size());
        assertEquals("Both mics",menu.get(4).label);
        assertTrue(menu.get(4).accepts(12,TYPE_BUILTIN_MIC));
        assertFalse(menu.get(4).accepts(4,TYPE_BUILTIN_MIC));
        assertEquals(4,choices(Arrays.asList(bottom,back),true).size());
    }

    @Test public void unknownPositionsStayDistinctAndNeverInventDirections(){
        List<MicInput> old=choices(Arrays.asList(phone(6,""),phone(8,"")),false);
        assertEquals(4,old.size());
        assertNotEquals(old.get(2).label,old.get(3).label);
        assertTrue(old.get(2).key.isEmpty());
        assertFalse(old.get(2).matches(old.get(3)));
        assertSame(PHONE,restore(old,old.get(3).key));
        List<MicInput> duplicate=choices(Arrays.asList(phone(3,"rear"),phone(4,"rear")),true);
        assertTrue(duplicate.get(2).key.isEmpty());
        assertNotEquals(duplicate.get(2).label,duplicate.get(3).label);
        List<MicInput> vendor=choices(Arrays.asList(phone(2,"vendor-port-a"),phone(4,"vendor-port-b")),true);
        assertFalse(vendor.get(2).key.isEmpty());
        assertFalse(vendor.get(2).key.contains("vendor"));
        assertFalse(vendor.get(2).title.contains("vendor"));
        assertNotEquals(vendor.get(2).key,vendor.get(3).key);
    }

    @Test public void sharedArrayOffersHintsOnlyWhereSupported()throws IOException{
        List<Port> devices=Arrays.asList(bottom,bottom,usb);
        List<MicInput> old=choices(devices,false);
        assertEquals(3,old.size());
        assertSame(PHONE,old.get(1));
        List<MicInput> modern=choices(devices,true);
        assertEquals(5,modern.size());
        MicInput screen=modern.get(2),away=modern.get(3);
        assertTrue(screen.focus());assertTrue(away.focus());
        assertFalse(screen.exact());assertFalse(away.exact());
        assertEquals(4,screen.preferredId(devices));
        assertFalse(screen.accepts(21,TYPE_USB_HEADSET));
        assertFalse(screen.routeName(bottom,false).equals(screen.routeName(bottom,true)));
        assertSame(screen,restore(modern,screen.key));
        assertSame(PHONE,restore(old,screen.key));
    }

    @Test public void virtualAndPlaybackDevicesDoNotBecomeMicChoices()throws IOException{
        List<Port> devices=Arrays.asList(new Port(8,TYPE_TELEPHONY,"",""),new Port(14,TYPE_BUILTIN_SPEAKER,"",""),usb);
        List<MicInput> menu=choices(devices,true);
        assertEquals(2,menu.size());
        assertEquals(21,menu.get(1).preferredId(devices));
        assertThrows(IOException.class,()->PHONE.preferredId(devices));
        assertEquals(Collections.singletonList(AUTO),choices(Collections.emptyList(),true));
    }

    @Test public void calibrationIsPerSelectionAndPreservesLegacyDefaults(){
        String pair="oldSavedPair";
        assertEquals(pair,PHONE.timingKey(pair,false));
        assertEquals(pair,AUTO.timingKey(pair,false));
        List<MicInput> named=choices(Arrays.asList(bottom,top),true);
        assertNotEquals(named.get(2).timingKey(pair,false),named.get(3).timingKey(pair,false));
        List<MicInput> hints=choices(Collections.singletonList(bottom),true);
        assertEquals(pair,hints.get(2).timingKey(pair,false));
        assertNotEquals(hints.get(2).timingKey(pair,true),hints.get(3).timingKey(pair,true));
    }
}
