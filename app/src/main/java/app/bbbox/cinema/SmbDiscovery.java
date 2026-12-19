package app.bbbox.cinema;

import androidx.annotation.RequiresApi;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.SystemClock;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One short, foreground-only discovery session shared by the phone and Presentation.
 * DNS-SD services advertise SMB explicitly. WS-Discovery computers are labelled separately.
 * No file connection, accounts, or saved credentials are involved in discovery.
 */
final class SmbDiscovery {
    static final String TYPE="_smb._tcp.";
    private static final long TIMEOUT=10000;
    private final MainActivity app;
    private final NsdManager nsd;
    private final ConnectivityManager connectivity;
    private boolean visible;
    private Scan scan;
    private String reason="";
    private List<SmbDevice> devices=Collections.emptyList();

    SmbDiscovery(MainActivity app) {
        this.app=app;
        nsd=app.getSystemService(NsdManager.class);
        connectivity=app.getSystemService(ConnectivityManager.class);
    }

    List<SmbDevice> devices() { return devices; }
    boolean running() { return scan!=null; }
    String status() {
        if (!reason.isEmpty()) return reason;
        if (devices.isEmpty()) return running() ? "正在查找局域网设备…" : "未发现设备，请检查网络发现设置";
        return (running() ? "正在扫描  ·  " : "扫描完成  ·  ") + devices.size()+" 台设备";
    }

    void setVisible(boolean yes) {
        if (visible==yes) return;
        visible=yes;
        if (yes) restart();
        else stop();
    }

    private void stop() {
        Scan old=scan;
        scan=null;
        if (old!=null) old.cancel();
    }

    void restart() {
        if (!visible) return;
        stop();
        reason="";
        devices=Collections.emptyList();
        try {
            Network local=localNetwork();
            LinkProperties link=local==null ? null : connectivity.getLinkProperties(local);
            if (link==null || link.getLinkAddresses().isEmpty()) {
                reason="请连接 Wi-Fi 或有线局域网后重试";
            } else {
                scan=new Scan(local,link);
                scan.begin();
            }
        } catch (RuntimeException denied) {
            stop();
            reason="系统未允许局域网发现，请检查网络权限";
        }
        app.devicesChanged();
    }

    private boolean local(Network network) {
        NetworkCapabilities c=network==null ? null : connectivity.getNetworkCapabilities(network);
        return c!=null && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                 c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    @SuppressWarnings("deprecation")
    private Network localNetwork() {
        if (connectivity==null) return null;
        Network active=connectivity.getActiveNetwork();
        if (local(active)) return active;
        // A Wi-Fi network without Internet may be present alongside mobile data.
        for (Network n:connectivity.getAllNetworks()) if (local(n)) return n;
        return null;
    }

    private final class Scan implements NsdManager.DiscoveryListener {
        private final Network network;
        private final LinkProperties link;
        private final SmbDevice.Catalog catalog=new SmbDevice.Catalog();
        private final Map<String,Runnable> watches=new HashMap<>();
        private final ArrayDeque<NsdServiceInfo> awaiting=new ArrayDeque<>();
        private final Runnable end=() -> {
            if (scan!=this) return;
            stop();
            app.devicesChanged();
        };
        private boolean started, resolving;
        private volatile boolean cancelled;
        private volatile MulticastSocket socket;

        Scan(Network network,LinkProperties link) {
            this.network=network;
            this.link=link;
        }

        void begin() {
            app.main.postDelayed(end,TIMEOUT);
            try {
                if (Build.VERSION.SDK_INT>=33) {
                    nsd.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,network,app.getMainExecutor(),this);
                } else nsd.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,this);
                started=true;
            } catch (RuntimeException ignored) { started=false; }
            app.workers.execute(this::computers);
        }

        void cancel() {
            cancelled=true;
            app.main.removeCallbacks(end);
            MulticastSocket current=socket;
            if (current!=null) current.close();
            if (started) {
                try { nsd.stopServiceDiscovery(this); } catch (RuntimeException ignored) { }
            }
            started=false;
            for (Runnable stop:watches.values()) stop.run();
            watches.clear();
            awaiting.clear();
        }

        private void post(Runnable action) {
            if (!cancelled) app.main.post(() -> { if (scan==this && !cancelled) action.run(); });
        }

        private void changed() {
            List<SmbDevice> result=catalog.snapshot();
            if (!result.equals(devices)) {
                devices=result;
                app.devicesChanged();
            }
        }

        private boolean onLink(InetAddress address) {
            for (LinkAddress a:link.getLinkAddresses()) {
                if (Wsd.sameLink(a.getAddress(),a.getPrefixLength(),address)) return true;
            }
            return false;
        }

        @Override public void onDiscoveryStarted(String type) { }
        @Override public void onDiscoveryStopped(String type) { post(() -> started=false); }
        @Override public void onStartDiscoveryFailed(String type,int error) { post(() -> started=false); }
        @Override public void onStopDiscoveryFailed(String type,int error) { }

        @Override public void onServiceFound(NsdServiceInfo service) {
            post(() -> {
                String id=service.getServiceName();
                if (id==null || watches.containsKey(id) || watches.size()>=48) return;
                if (Build.VERSION.SDK_INT>=33 && service.getNetwork()!=null &&
                        !network.equals(service.getNetwork())) return;
                watches.put(id,() -> {});
                if (Build.VERSION.SDK_INT>=34 && watch(service,id)) return;
                awaiting.add(service);
                resolveNext();
            });
        }

        @Override public void onServiceLost(NsdServiceInfo info) {
            post(() -> lost(info.getServiceName()));
        }

        private void lost(String id) {
            Runnable stop=watches.remove(id);
            if (stop!=null) stop.run();
            catalog.remove("dns:"+id);
            changed();
        }

        @RequiresApi(34)
        private boolean watch(NsdServiceInfo info,String id) {
            NsdManager.ServiceInfoCallback callback=new NsdManager.ServiceInfoCallback() {
                @Override public void onServiceInfoCallbackRegistrationFailed(int code) {
                    post(() -> {
                        if (!watches.containsKey(id)) return;
                        watches.put(id,() -> {});
                        awaiting.add(info);
                        resolveNext();
                    });
                }
                @Override public void onServiceInfoCallbackUnregistered() { }
                @Override public void onServiceUpdated(NsdServiceInfo updated) {
                    post(() -> resolved(id,updated));
                }
                @Override public void onServiceLost() { post(() -> lost(id)); }
            };
            try {
                nsd.registerServiceInfoCallback(info,app.getMainExecutor(),callback);
                watches.put(id,() -> {
                    try { nsd.unregisterServiceInfoCallback(callback); } catch (RuntimeException ignored) { }
                });
                return true;
            } catch (RuntimeException unsupported) { return false; }
        }

        // Older NSD releases only support one outstanding resolution.
        @SuppressWarnings("deprecation")
        private void resolveNext() {
            while (!resolving && !awaiting.isEmpty() && !cancelled) {
                NsdServiceInfo info=awaiting.remove();
                String id=info.getServiceName();
                if (!watches.containsKey(id)) continue;
                resolving=true;
                try {
                    nsd.resolveService(info,new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo s,int code) {
                            post(() -> { resolving=false; resolveNext(); });
                        }
                        @Override public void onServiceResolved(NsdServiceInfo s) {
                            post(() -> { resolving=false; resolved(id,s); resolveNext(); });
                        }
                    });
                } catch (RuntimeException unavailable) { resolving=false; }
            }
        }

        @SuppressWarnings("deprecation")
        private void resolved(String id,NsdServiceInfo info) {
            if (!watches.containsKey(id) || info.getPort()<1 || info.getPort()>65535) return;
            List<InetAddress> options=Build.VERSION.SDK_INT>=34 ? info.getHostAddresses()
                    : Collections.singletonList(info.getHost());
            List<InetAddress> allowed=new ArrayList<>();
            for (InetAddress a:options) if (onLink(a)) allowed.add(a);
            InetAddress address=SmbDevice.preferred(allowed);
            if (address!=null) {
                catalog.put("dns:"+id,new SmbDevice(id,address.getHostAddress(),info.getPort(),SmbDevice.Kind.SMB));
                changed();
            }
        }

        // WS-Discovery replies are unicast to our ephemeral source port. No multicast
        // receiver or persistent Wi-Fi multicast lock is necessary for this exchange.
        private void computers() {
            if (cancelled || link.getInterfaceName()==null) return;
            for (LinkAddress a:link.getLinkAddresses()) {
                if (!(a.getAddress() instanceof Inet4Address)) continue;
                try (MulticastSocket out=new MulticastSocket(null)) {
                    socket=out;
                    if (cancelled) return;
                    network.bindSocket(out);
                    out.bind(new InetSocketAddress(a.getAddress(),0));
                    out.setNetworkInterface(NetworkInterface.getByName(link.getInterfaceName()));
                    out.setTimeToLive(1);
                    out.setSoTimeout(360);
                    String id="urn:uuid:"+UUID.randomUUID();
                    byte[] query=Wsd.query(id);
                    DatagramPacket probe=new DatagramPacket(query,query.length,InetAddress.getByName("239.255.255.250"),3702);
                    byte[] buffer=new byte[Wsd.LIMIT+1];
                    DatagramPacket reply=new DatagramPacket(buffer,buffer.length);
                    long start=SystemClock.elapsedRealtime();
                    int sent=0, received=0;
                    while (!cancelled && received<128) {
                        long elapsed=SystemClock.elapsedRealtime()-start;
                        if (elapsed>=5600) break;
                        if (sent<2 && elapsed>=sent*1400L) { out.send(probe); sent++; }
                        reply.setLength(buffer.length);
                        try { out.receive(reply); } catch (SocketTimeoutException e) { continue; }
                        received++;
                        InetAddress from=reply.getAddress();
                        if (!Wsd.sameLink(a.getAddress(),a.getPrefixLength(),from)
                                || !Wsd.isComputer(buffer,reply.getLength(),id)) continue;
                        String host=from.getHostAddress();
                        post(() -> {
                            catalog.put("wsd:"+host,new SmbDevice("网络电脑",host,445,SmbDevice.Kind.COMPUTER));
                            changed();
                        });
                    }
                    return;
                } catch (RuntimeException | IOException ignored) {
                    // An interface can disappear or multicast can be blocked. DNS-SD still runs.
                } finally { socket=null; }
            }
        }
    }
}
