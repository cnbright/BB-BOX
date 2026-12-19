package app.bbbox.cinema;

import com.rapid7.client.dcerpc.mssrvs.dto.NetShareInfo1;

import org.junit.Test;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class SmbDiscoveryTest {
    private static final String ID = "urn:uuid:9b52900a-ab52-4cd3-9674-666bd276cff7";
    private static final String REPLY = """
            <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
              xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing"
              xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
              xmlns:p="http://schemas.microsoft.com/windows/pub/2005/07">
              <s:Header>
                <a:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/ProbeMatches</a:Action>
                <a:RelatesTo>%s</a:RelatesTo>
              </s:Header>
              <s:Body><d:ProbeMatches><d:ProbeMatch>
              <d:Types>wsdp:Device  p:Computer</d:Types>
              <d:XAddrs>https://ignored.invalid/</d:XAddrs>
              </d:ProbeMatch></d:ProbeMatches></s:Body>
            </s:Envelope>
            """.formatted(ID);

    private static boolean reply(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return Wsd.isComputer(bytes,bytes.length,ID);
    }

    @Test public void onlyAnswersToTheCurrentComputerQueryAreRecognized() {
        String query = new String(Wsd.query(ID),StandardCharsets.UTF_8);
        assertTrue(query.contains(ID));
        assertTrue(query.contains("wsdp:Device"));
        assertFalse(reply(query));
        assertTrue(reply(REPLY));
        assertTrue(reply(REPLY.replace("xmlns:p=","xmlns:pub=").replace("p:Computer","pub:Computer")));
        assertFalse(reply(REPLY.replace(ID,"urn:uuid:stale")));
        assertFalse(reply(REPLY.replace("p:Computer","p:Printer")));
        assertFalse(reply(REPLY.replace("pub/2005/07","unknown")));
        assertFalse(reply(REPLY.replace("discovery/ProbeMatches","discovery/Bye")));
        assertFalse(reply(REPLY.replace("<d:Types>","<d:Other>").replace("</d:Types>","</d:Other>")));
    }

    @Test public void malformedAndOversizedResponsesAreDiscarded() {
        assertFalse(reply("<!DOCTYPE s [<!ENTITY sample 'X'>]>"+REPLY));
        assertFalse(reply(REPLY.substring(0,REPLY.length()-3)));
        assertFalse(reply(REPLY.replace("p:Computer","p:Comp\0uter")));
        assertFalse(reply(REPLY+" ".repeat(Wsd.LIMIT)));
        assertFalse(Wsd.isComputer(new byte[12],13,ID));
        assertFalse(Wsd.isComputer(null,0,ID));
    }

    @Test public void announcementsMustBeOnThisLink() throws Exception {
        InetAddress local=InetAddress.getByName("192.168.3.7");
        assertTrue(Wsd.sameLink(local,23,InetAddress.getByName("192.168.2.190")));
        assertFalse(Wsd.sameLink(local,24,InetAddress.getByName("192.168.2.190")));
        assertFalse(Wsd.sameLink(local,24,InetAddress.getByName("192.168.7.1")));
        assertFalse(Wsd.sameLink(local,0,InetAddress.getByName("127.0.0.1")));
        assertFalse(Wsd.sameLink(local,1,InetAddress.getByName("239.255.255.250")));
        assertFalse(Wsd.sameLink(local,24,InetAddress.getByName("fd00::123")));
        assertTrue(Wsd.sameLink(InetAddress.getByName("fd00::1"),64,InetAddress.getByName("fd00::123")));
    }

    @Test public void prefersIpv4AndDoesNotUseALoopbackService() throws Exception {
        InetAddress local=InetAddress.getByName("fe80::42");
        InetAddress ipv6=InetAddress.getByName("fd00:2::42");
        InetAddress ipv4=InetAddress.getByName("192.168.7.14");
        assertEquals(ipv4,SmbDevice.preferred(List.of(local,ipv6,ipv4)));
        assertEquals(ipv6,SmbDevice.preferred(List.of(local,ipv6)));
        assertNull(SmbDevice.preferred(Arrays.asList(null,InetAddress.getByName("127.0.0.1"),
                InetAddress.getByName("::"),InetAddress.getByName("224.0.0.251"))));
    }

    @Test public void duplicateAliasesAndWsdJoinWithoutHidingOtherPorts() {
        SmbDevice.Catalog catalog = new SmbDevice.Catalog();
        SmbDevice pc = new SmbDevice("PC","192.168.5.5",445,SmbDevice.Kind.COMPUTER);
        SmbDevice nas = new SmbDevice("家庭影院","192.168.5.5",445,SmbDevice.Kind.SMB);
        SmbDevice alt = new SmbDevice("备份","192.168.5.5",1445,SmbDevice.Kind.SMB);
        catalog.put("wsd",pc);
        catalog.put("alt",alt);
        catalog.put("dns",nas);
        catalog.put("alias",nas);
        assertEquals(List.of(nas,alt),catalog.snapshot());
        catalog.remove("dns");
        assertEquals(List.of(nas,alt),catalog.snapshot());
        catalog.remove("alias");
        assertEquals(List.of(pc,alt),catalog.snapshot());
    }

    @Test public void shareNamesCannotChangeTheChosenServer() {
        SmbDevice device = new SmbDevice("NAS\n\u202e家","fe80::42%wlan0",1445,SmbDevice.Kind.SMB);
        assertEquals("NAS  家",device.name());
        assertEquals("[fe80::42%wlan0]:1445/影片",device.folder("影片").external());
        assertEquals("[fe80::42%wlan0]:1445/影片/VR",device.path("影片/VR").external());
        assertThrows(IllegalArgumentException.class,() -> device.path("smb://other/Movies"));
        assertThrows(IllegalArgumentException.class,() -> device.path("影片/../文件夹"));
        assertThrows(IllegalArgumentException.class,() -> device.folder("a/b"));
        assertThrows(IllegalArgumentException.class,() -> new SmbDevice("", "test",0,SmbDevice.Kind.SMB));
        String longName = "🎬".repeat(70);
        assertEquals("🎬".repeat(64),new SmbDevice(longName,"test",445,SmbDevice.Kind.SMB).name());
    }

    @Test public void onlyVisibleDiskSharesArePresented() {
        assertEquals(List.of("Movies","音乐"), SmbShare.diskFolders(List.of(
                new NetShareInfo1("IPC$",3,""),
                new NetShareInfo1("C$",0x80000000,""),
                new NetShareInfo1("Printer",1,""),
                new NetShareInfo1("音乐",0,""),
                new NetShareInfo1("Movies",0,""),
                new NetShareInfo1("movies",0,""),
                new NetShareInfo1("..",0,""),
                new NetShareInfo1("one/two",0,""),
                new NetShareInfo1("one\ntwo\nthree",0,""),
                new NetShareInfo1("hidden$",0,""))));
    }
}
