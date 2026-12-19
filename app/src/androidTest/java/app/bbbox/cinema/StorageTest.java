package app.bbbox.cinema;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import androidx.annotation.OptIn;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSpec;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@OptIn(markerClass=UnstableApi.class)
@RunWith(AndroidJUnit4.class)
public class StorageTest {
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void aSavedShareCanBeReopenedAfterProcessLoss() throws Exception {
        Library.Source source=Library.Source.remote("Test share",ShareAddress.parse("test.invalid/Movies"),"testonly");
        String marker="not-a-real-credential";
        String sealed=Library.seal(source,marker);
        assertFalse(sealed.contains(marker));
        Library first=new Library(context);
        Library.Source saved=first.addServer(source,marker,sealed);
        try {
            Library next=new Library(context);
            Library.Source read=next.source(saved.id());
            assertEquals(sealed,read.secret());
            assertEquals(marker,next.account(read).password());
            assertFalse(next.account(read).toString().contains(marker));
            next.forgetPassword(read);
            assertNull("Bad login should not re-read a rejected password",next.account(read));
            next.unlock(read,"new-session-value");
            assertEquals("new-session-value",next.account(read).password());
        } finally {
            first.remove(saved);
        }
    }

    @Test public void unsavedPasswordsAreSessionOnly() {
        Library.Source source=Library.Source.remote("test",ShareAddress.parse("test.invalid/Movies"),"testonly");
        Library first=new Library(context);
        Library.Source saved=first.addServer(source,"temp","");
        try {
            assertNotNull(first.account(saved));
            assertNull(new Library(context).account(saved));
        } finally { first.remove(saved); }
    }

    @Test public void canListDiskSharesOnTheIsolatedServer() throws Exception {
        assumeTrue(InstrumentationRegistry.getArguments().containsKey("localSamba"));
        SmbDevice device = new SmbDevice("Test NAS", "127.0.0.1", 14745, SmbDevice.Kind.SMB);
        java.util.List<String> folders = SmbShare.folders(device,"viewer","movie");
        assertTrue(folders.toString(),folders.contains("Movies"));
        assertFalse(folders.stream().anyMatch(name -> name.endsWith("$")));
        if (InstrumentationRegistry.getArguments().containsKey("guestSamba")) {
            assertTrue(folders.contains("家庭相册"));
            assertTrue(SmbShare.folders(device,"","").contains("Public"));
            SmbShare.Account guest = new SmbShare.Account("guest-test",device.folder("Public"),"","");
            try (SmbShare share = new SmbShare(guest)) {
                assertTrue(share.list("").stream().anyMatch(f -> f.name().equals("stream_sbs.mp4")));
            }
        }
    }

    @Test public void selectingAnExistingFolderPreservesItsIdentity() {
        Library library = new Library(context);
        ShareAddress path = ShareAddress.parse("test.invalid:1445/影片/全景");
        Library.Source original = library.addServer(
                library.prepareServer("我的全景",path,"viewer"),"temp","");
        try {
            Library.Source again = library.prepareServer("",path,"viewer");
            assertEquals(original.id(),again.id());
            assertEquals(original.label(),again.label());
            assertNotEquals(original.id(),library.prepareServer("",path,"other").id());
            assertNotEquals(original.id(),library.prepareServer("",ShareAddress.parse("test.invalid/影片/全景"),"viewer").id());
            library.addServer(again,"new","");
            assertEquals(1, library.sources(true).stream().filter(s -> s.id().equals(original.id())).count());
            assertEquals("new",library.account(again).password());
        } finally { library.remove(original); }
    }

    /** A sparse read-only fixture with a nine-byte marker at 4352 MiB. */
    @Test public void smbSeeksPastTheUnsigned32BitBoundary() throws Exception {
        assumeTrue(InstrumentationRegistry.getArguments().containsKey("largeSamba"));
        long markerOffset=4352L*1024*1024;
        SmbShare.Account account=new SmbShare.Account("smb-test",
                ShareAddress.parse("127.0.0.1:14745/Movies"),"viewer","movie");
        SmbShare.Stream data=new SmbShare.Stream(account,"large-range.dat");
        Uri u=Uri.parse("smb://smb-test/large-range.dat");
        byte[] result=new byte[32];
        try {
            assertEquals(markerOffset+9,data.open(new DataSpec(u)));
            data.close();
            assertEquals(12,data.open(new DataSpec.Builder().setUri(u).setPosition(markerOffset-3).build()));
            assertEquals(12,data.read(result,2,22));
            assertEquals(0,result[4]);
            assertEquals("BBBOX4096",new String(result,5,9,java.nio.charset.StandardCharsets.US_ASCII));
            assertEquals(C.RESULT_END_OF_INPUT,data.read(result,0,1));
        } finally { data.close(); }
    }

    /**
     * The isolated Samba fixture stream_sbs.mp4 contains 128 consecutive copies of
     * androidTest/assets/eyes_sbs.mp4 so this read spans multiple network blocks.
     */
    @Test public void readsRealSmbOffsetsAcrossBlockBoundariesAndAtEof() throws Exception {
        Bundle args=InstrumentationRegistry.getArguments();
        assumeTrue(args.containsKey("localSamba"));
        ShareAddress address=ShareAddress.parse("127.0.0.1:14745/Movies");
        SmbShare.Account account=new SmbShare.Account("smb-test",address,"viewer","movie");
        try(SmbShare share=new SmbShare(account)) {
            assertTrue(share.list("").stream().anyMatch(f -> f.name().equals("stream_sbs.mp4")));
        }
        SmbShare.Stream data=new SmbShare.Stream(account,"stream_sbs.mp4");
        Uri u=Uri.parse("smb://smb-test/stream_sbs.mp4");
        byte[] bytes=new byte[1300137];
        int from=483111;
        try {
            DataSpec spec=new DataSpec.Builder().setUri(u).setPosition(from).setLength(bytes.length).build();
            assertEquals(bytes.length,data.open(spec));
            int offset=0;
            while (offset<bytes.length) {
                int count=data.read(bytes,offset,Math.min(32009,bytes.length-offset));
                assertTrue(count>0);
                offset+=count;
            }
            assertEquals(0,data.read(bytes,0,0));
            assertEquals(C.RESULT_END_OF_INPUT,data.read(bytes,0,37));
            Context test=InstrumentationRegistry.getInstrumentation().getContext();
            ByteArrayOutputStream fixture=new ByteArrayOutputStream();
            try(InputStream in=test.getAssets().open("eyes_sbs.mp4")) {
                byte[] block=new byte[4096];
                int n;
                while((n=in.read(block))!=-1) fixture.write(block,0,n);
            }
            byte[] pattern=fixture.toByteArray();
            assertTrue(pattern.length*128>=from+bytes.length);
            byte[] ref=new byte[bytes.length];
            for(int i=0;i<ref.length;i++) ref[i]=pattern[(from+i)%pattern.length];
            assertArrayEquals(ref,bytes);
            data.close();
            long length=data.open(new DataSpec(u));
            assertEquals(128L*pattern.length,length);
            data.close();
            assertEquals(7,data.open(new DataSpec.Builder().setUri(u).setPosition(length-7).build()));
            assertEquals(7,data.read(bytes,0,20));
            assertEquals(C.RESULT_END_OF_INPUT,data.read(bytes,0,20));
        } finally {
            data.close();
        }
    }
}
