package app.bbbox.cinema;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A transient service announcement, never an instruction to send a saved password. */
record SmbDevice(String name, String host, int port, Kind kind) {
    enum Kind { SMB, COMPUTER }

    SmbDevice {
        if (host == null || host.isEmpty() || port < 1 || port > 65535)
            throw new IllegalArgumentException("无效的服务地址");
        name = cleanName(name);
        if (name.isEmpty()) name = kind == Kind.SMB ? "SMB 文件服务器" : "局域网电脑";
    }

    private static String cleanName(String s) {
        if (s == null) return "";
        String text = s.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").trim();
        return text.codePointCount(0,text.length()) > 64 ? text.substring(0,text.offsetByCodePoints(0,64)) : text;
    }

    String authority() {
        return ShareAddress.authority(host, port);
    }

    String detail() {
        return (kind == Kind.SMB ? "SMB" : "WSD 电脑") + "  ·  " + authority();
    }

    ShareAddress folder(String share) {
        if (!ShareAddress.validPart(share)) throw new IllegalArgumentException("请填写共享名");
        return new ShareAddress(host, port, share, "");
    }

    /** Treat the label and port as a service tuple, never an arbitrary URL. */
    ShareAddress path(String relative) {
        return ShareAddress.parse(authority()+"/"+relative.trim());
    }

    /** mDNS advertisements can have both address families. Prefer one usable IPv4. */
    static InetAddress preferred(List<InetAddress> addresses) {
        InetAddress best = null;
        for (InetAddress a : addresses) {
            if (a == null || a.isLoopbackAddress() || a.isAnyLocalAddress() || a.isMulticastAddress()) continue;
            if (a instanceof Inet4Address) return a;
            if (best == null || (best.isLinkLocalAddress() && !a.isLinkLocalAddress())) best=a;
        }
        return best;
    }

    /** Keep a stable row order while resolving or losing several names for one host. */
    static final class Catalog {
        private final Map<String,SmbDevice> services = new LinkedHashMap<>();

        void put(String serviceId, SmbDevice device) {
            if (services.size()<96 || services.containsKey(serviceId)) services.put(serviceId,device);
        }

        void remove(String serviceId) { services.remove(serviceId); }
        List<SmbDevice> snapshot() {
            Map<String,SmbDevice> unified = new LinkedHashMap<>();
            for (SmbDevice d : services.values()) {
                SmbDevice old = unified.get(d.authority());
                if (old == null || (old.kind == Kind.COMPUTER && d.kind == Kind.SMB))
                    unified.put(d.authority(), d);
            }
            return new ArrayList<>(unified.values());
        }
    }
}
