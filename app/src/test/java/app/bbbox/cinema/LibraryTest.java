package app.bbbox.cinema;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.List;

public class LibraryTest {
    @Test public void supportsSmbUrlsUncPathsAndCustomPorts() {
        ShareAddress smb=ShareAddress.parse("smb://NAS-HOME:1445/Movies/动画/新 片/");
        assertEquals("nas-home",smb.host());
        assertEquals(1445,smb.port());
        assertEquals("Movies",smb.share());
        assertEquals("动画\\新 片\\2026\\光.mkv",smb.path("2026\\光.mkv"));
        assertEquals("nas-home:1445/Movies/动画/新 片",smb.external());
        assertEquals(smb,ShareAddress.parse(smb.external()));
        ShareAddress win=ShareAddress.parse("\\\\192.168.1.10\\Videos\\Comedy");
        assertEquals(445,win.port());
        assertEquals("Comedy",win.path(""));
        assertEquals("192.168.1.10/Videos/Comedy",win.external());
        assertEquals("[::1]:17000/Movies",ShareAddress.parse("[::1]:17000/Movies").external());
    }

    @Test public void rejectDirectoryEscapeCredentialsAndBadEndpoints() {
        for (String bad : new String[]{"", "192.168.1.21", "server/", "/Movies",
                "bad host/Movies", "smb://guest@nas/Movies","host/Movies/../other",
                "host:0/Movies", "host:65536/Movies", "host:abc/Movies", "https://host/Movies"}) {
            assertThrows(bad,IllegalArgumentException.class,() -> ShareAddress.parse(bad));
        }
        ShareAddress addr=ShareAddress.parse("nas/videos/allowed");
        for(String path : new String[]{"..\\other",".","a\\..\\b","\\absolute","path/to/file","m:notes"})
            assertThrows(IllegalArgumentException.class,() -> addr.path(path));
    }

    @Test public void sortingAndExtensionFiltering() {
        MediaRef folder=new MediaRef("one","tree","zz",0,true);
        MediaRef b=new MediaRef("one","b","Bravo.mp4",1234,false);
        MediaRef a=new MediaRef("one","a","alpha.mkv",1234,false);
        List<MediaRef> entries=Arrays.asList(b,a,folder);
        Library.sort(entries);
        assertEquals(Arrays.asList(folder,a,b),entries);
        assertTrue(Formats.isMovie("主片.M2TS","application/octet-stream"));
        assertTrue(Formats.isMovie("clip","video/mp4"));
        assertFalse(Formats.isMovie("image.mp4.txt","text/plain"));
    }

    @Test public void timeAndSizeUseLongValues() {
        assertEquals("00:00",Formats.time(-1));
        assertEquals("01:01",Formats.time(61001));
        assertEquals("10:02:03",Formats.time(36123000));
        assertEquals("16.00 GB",Formats.bytes(1L<<34));
    }
}
