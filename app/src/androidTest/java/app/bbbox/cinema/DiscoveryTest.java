package app.bbbox.cinema;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Bundle;
import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt in only on an isolated emulator. Never submits credentials from a discovery result. */
@RunWith(AndroidJUnit4.class)
public class DiscoveryTest {
    private static final class Service implements NsdManager.RegistrationListener, AutoCloseable {
        final NsdManager manager;
        final CountDownLatch ready = new CountDownLatch(1);
        volatile String name;
        Service(Context context) {
            manager = context.getSystemService(NsdManager.class);
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName("Nebula NAS");
            info.setServiceType(SmbDiscovery.TYPE);
            info.setPort(14745);
            manager.registerService(info,NsdManager.PROTOCOL_DNS_SD,this);
        }
        @Override public void onRegistrationFailed(NsdServiceInfo i,int error) { ready.countDown(); }
        @Override public void onServiceRegistered(NsdServiceInfo i) { name = i.getServiceName(); ready.countDown(); }
        @Override public void onServiceUnregistered(NsdServiceInfo i) { }
        @Override public void onUnregistrationFailed(NsdServiceInfo i,int error) { }
        @Override public void close() {
            if (name!=null) manager.unregisterService(this);
        }
    }

    private static void await(ActivityScenario<MainActivity> scenario, int timeout,
                              String expected, Predicate<MainActivity> condition) {
        long end = SystemClock.elapsedRealtime()+timeout;
        AtomicBoolean ok = new AtomicBoolean();
        do {
            scenario.onActivity(a -> ok.set(condition.test(a)));
            if (ok.get()) return;
            SystemClock.sleep(80);
        } while (SystemClock.elapsedRealtime()<end);
        scenario.onActivity(a -> fail(expected + " / " + a.discovery.status() + " / " + a.discovery.devices()));
    }

    @Test public void isolatedWsdComputerReplyAppearsSeparatelyFromSmb() throws Exception {
        assumeTrue(InstrumentationRegistry.getArguments().containsKey("localWsd"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        Network network = cm.getActiveNetwork();
        LinkProperties link = cm.getLinkProperties(network);
        assertNotNull(link);
        NetworkInterface nic = NetworkInterface.getByName(link.getInterfaceName());
        InetAddress self = link.getLinkAddresses().stream().map(a -> a.getAddress())
                .filter(a -> a instanceof Inet4Address).findFirst().orElseThrow(AssertionError::new);
        // Only the test emulator's own virtual Wi-Fi can be a fixture.
        assertEquals("10.0.2.16",self.getHostAddress());
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
             MulticastSocket responder = new MulticastSocket(null)) {
            network.bindSocket(responder);
            responder.setReuseAddress(true);
            responder.bind(new InetSocketAddress(3702));
            responder.joinGroup(new InetSocketAddress("239.255.255.250",3702),nic);
            responder.setSoTimeout(600);
            scenario.onActivity(a -> a.visit(Browser.Section.LAN));
            long until = SystemClock.elapsedRealtime()+4500;
            byte[] data = new byte[2048];
            boolean answered = false;
            while (SystemClock.elapsedRealtime()<until) {
                DatagramPacket incoming = new DatagramPacket(data,data.length);
                try { responder.receive(incoming); } catch (SocketTimeoutException noData) { continue; }
                if (!self.equals(incoming.getAddress())) continue;
                String xml = new String(data,0,incoming.getLength(),StandardCharsets.UTF_8);
                int from=xml.indexOf("<a:MessageID>"), to=xml.indexOf("</a:MessageID>");
                if (from<0 || to<from+13 || !xml.contains("wsdp:Device")) continue;
                String id=xml.substring(from+13,to);
                if (!id.matches("urn:uuid:[0-9a-f-]{36}")) continue;
                String response = """
                    <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
                        xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                        xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                        xmlns:pub="http://schemas.microsoft.com/windows/pub/2005/07">
                      <s:Header><a:RelatesTo>%s</a:RelatesTo>
                        <a:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/ProbeMatches</a:Action>
                      </s:Header>
                      <s:Body><d:ProbeMatches><d:ProbeMatch><d:Types>pub:Computer</d:Types>
                      </d:ProbeMatch></d:ProbeMatches></s:Body>
                    </s:Envelope>
                    """;
                byte[] answer=String.format(java.util.Locale.ROOT,response,id).getBytes(StandardCharsets.UTF_8);
                assertTrue("Android XML parser", Wsd.isComputer(answer,answer.length,id));
                responder.send(new DatagramPacket(answer,answer.length,self,incoming.getPort()));
                answered=true;
                break;
            }
            assertTrue("No local multicast from discovery",answered);
            await(scenario,2000,"WSD distinguishes a computer from an advertised share",
                    a -> a.discovery.devices().stream().anyMatch(d -> d.kind()==SmbDevice.Kind.COMPUTER
                            && d.port()==445 && self.getHostAddress().equals(d.host())));
        }
    }

    @Test public void androidDnsSdFindsTheAdvertisedShareAndStopsWhenHidden() throws Exception {
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue(args.containsKey("localDiscovery"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        try (Service service = new Service(context)) {
            assertTrue("Timed out registering local service", service.ready.await(8, TimeUnit.SECONDS));
            assertNotNull("Cannot advertise the emulator service",service.name);
            // Optional window for manually testing the separately signed release on the same emulator.
            int seconds = Math.min(300,Integer.parseInt(args.getString("publishSeconds","0")));
            if (seconds>0) { SystemClock.sleep(seconds*1000L); return; }
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                scenario.onActivity(a -> {
                    assertFalse(a.discovery.running());
                    a.visit(Browser.Section.LAN);
                });
                await(scenario,1500,"discovery started",a -> a.discovery.running());
                await(scenario,10100,"expected an SMB service row",a -> a.discovery.devices().stream()
                        .anyMatch(d -> d.name().equals(service.name) && d.kind()==SmbDevice.Kind.SMB && d.port()==14745)
                        && a.browser.page.rows.stream().anyMatch(r -> r.title().equals(service.name)));
                scenario.onActivity(MainActivity::back);
                await(scenario,1200,"stopped on exit",a -> !a.discovery.running());
                scenario.onActivity(a -> a.sheets.network());
                await(scenario,1500,"phone dialog starts discovery",a -> a.sheets.networkVisible() && a.discovery.running());
                scenario.onActivity(a -> a.discovery.restart());
                await(scenario,10500,"refresh shows service",a -> a.discovery.devices().stream()
                        .anyMatch(d -> d.name().equals(service.name)));
                await(scenario,10700,"timeout retains devices",a -> !a.discovery.running() && !a.discovery.devices().isEmpty());
                scenario.onActivity(a -> a.sheets.dismiss());
                await(scenario,1200,"closed dialog",a -> !a.sheets.visible() && !a.discovery.running());
            }
        }
    }
}
