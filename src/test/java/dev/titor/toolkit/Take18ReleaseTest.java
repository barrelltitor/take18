package dev.titor.toolkit;

import java.io.IOException;
import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;

public class Take18ReleaseTest {
    private static final String URL="https://github.com/barrelltitor/take18/releases/download/v0.9.94/Take18.apk";
    private static final String RELEASE="""
        {"tag_name":"v0.9.94","draft":false,"prerelease":false,
         "assets":[{"name":"unrelated.zip"},
         {"name":"Take18.apk","size":573962,"state":"uploaded",
          "browser_download_url":"https://github.com/barrelltitor/take18/releases/download/v0.9.94/Take18.apk"}]}
        """;

    @Test public void stableVersionsAreComparedAsNumbers(){
        assertTrue(Take18Release.newer("0.9.100","0.9.99"));
        assertTrue(Take18Release.newer("0.10.0","0.9.95"));
        assertTrue(Take18Release.newer("1.0.0","0.99.99"));
        for(String bad:new String[]{"0.9.92","0.9.94","","0.9.95-beta","0.9","00.9.95","99999999999.0.0",
                "0.9.95/../download","1.2.3.4","0.10.1?x=1","1.2.3\n"})
            assertFalse(bad,Take18Release.newer(bad,"0.9.94"));
    }
    @Test public void aNewerReleasePointsDirectlyToItsApk()throws Exception{
        String version=Take18Release.available(RELEASE,"0.9.93");
        assertEquals("0.9.94",version);
        assertEquals(URL,Take18Release.apk(version));
        assertEquals("",Take18Release.available(RELEASE,"0.9.94"));
        assertEquals("",Take18Release.available(RELEASE,"0.9.95"));
        assertEquals("",Take18Release.available(RELEASE.replace("false","true"),"0.9.93"));
        assertEquals("",Take18Release.available(RELEASE.replace("prerelease\":false","prerelease\":true"),"0.9.93"));
    }
    @Test public void incompleteOrMisdirectedDownloadsAreRejected(){
        for(String bad:new String[]{RELEASE.replace("uploaded","new"),RELEASE.replace("573962","0"),
                RELEASE.replace("github.com","example.com"),RELEASE.replace("/download/v0.9.94","/download/v0.9.91"),
                RELEASE.replace("Take18.apk","Other.apk"),RELEASE.replace("v0.9.94","v1.0.0-beta"),
                RELEASE.replace(URL,URL+"?redirect=other")})
            assertThrows(IOException.class,()->Take18Release.available(bad,"0.9.93"));
        assertThrows(JSONException.class,()->Take18Release.available("{}","0.9.93"));
        assertThrows(IllegalArgumentException.class,()->Take18Release.apk("1.2.3/../../other"));
    }
    @Test public void checksAreThrottledAcrossReopensAndRecoverFromClockChanges(){
        long day=Take18Release.DAY;
        assertTrue(Take18Release.due(day,0));
        assertFalse(Take18Release.due(day+1,day));
        assertFalse(Take18Release.due(2*day-1,day));
        assertTrue(Take18Release.due(2*day,day));
        assertTrue(Take18Release.due(day,day+1));
    }
}
