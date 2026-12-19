package app.bbbox.cinema;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** SMB endpoint, with optional port and starting subdirectory. Credentials never enter URLs. */
record ShareAddress(String host, int port, String share, String root) {
    static ShareAddress parse(String text) {
        String s = text.trim().replace('\\', '/');
        if (s.regionMatches(true, 0, "smb://", 0, 6)) s = s.substring(6);
        else if (s.startsWith("//")) s = s.substring(2);
        if (s.contains("://") || s.indexOf('\0') != -1)
            throw new IllegalArgumentException("请填写 SMB 地址，例如 192.168.1.10/Movies");
        int slash = s.indexOf('/');
        if (slash < 1) throw new IllegalArgumentException("请在主机后填写共享名，例如 192.168.1.10/Movies");
        String authority = s.substring(0, slash).trim();
        String host = authority;
        String suffix = "";
        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            if (end < 2) throw new IllegalArgumentException("IPv6 主机请用方括号括起");
            host = authority.substring(1, end);
            suffix = authority.substring(end + 1);
        } else {
            int colon = authority.indexOf(':');
            if (colon >= 0) {
                host = authority.substring(0, colon);
                suffix = authority.substring(colon);
            }
        }
        if (host.isEmpty() || host.contains("@") || host.matches(".*[\\s?#\\[\\]].*"))
            throw new IllegalArgumentException("请只填写主机地址，帐号和密码分开输入");
        int port = 445;
        if (!suffix.isEmpty()) {
            if (!suffix.matches(":[0-9]{1,5}")) throw new IllegalArgumentException("端口格式不正确");
            port = Integer.parseInt(suffix.substring(1));
            if (port < 1 || port > 65535) throw new IllegalArgumentException("端口范围为 1 到 65535");
        }
        List<String> parts = new ArrayList<>();
        for (String part : s.substring(slash + 1).split("/")) {
            if (part.isEmpty()) continue;
            if (!validPart(part)) throw new IllegalArgumentException("共享路径中含有无效名称");
            parts.add(part);
        }
        if (parts.isEmpty()) throw new IllegalArgumentException("请在主机后填写共享名");
        String share = parts.remove(0);
        return new ShareAddress(host.toLowerCase(Locale.ROOT), port, share, String.join("\\", parts));
    }

    static boolean validPart(String name) {
        return !name.isEmpty() && !name.equals(".") && !name.equals("..") &&
                name.indexOf('/') < 0 && name.indexOf('\\') < 0 &&
                name.indexOf(':') < 0 && name.indexOf('\0') < 0;
    }

    static String authority(String host, int port) {
        return (host.contains(":") ? "[" + host + "]" : host) +
                (port == 445 ? "" : ":" + port);
    }

    String external() {
        return authority(host,port) + "/" + share +
                (root.isEmpty() ? "" : "/" + root.replace('\\', '/'));
    }

    String path(String relative) {
        if (relative.isEmpty()) return root;
        for (String part : relative.split("\\\\", -1))
            if (!validPart(part)) throw new IllegalArgumentException("路径无效");
        return root.isEmpty() ? relative : root + "\\" + relative;
    }
}
