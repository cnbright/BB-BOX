package app.bbbox.cinema;

import java.util.Locale;
import java.util.regex.Pattern;

final class Formats {
    private static final Pattern VIDEO = Pattern.compile("(?i).*\\.(mp4|m4v|mkv|mov|webm|avi|3gp|3gpp|ts|m2ts|mts|mpg|mpeg|vob|flv|ogv|f4v)$");
    private Formats() {}

    static boolean isMovie(String name, String mime) {
        return (mime != null && mime.startsWith("video/")) || VIDEO.matcher(name).matches();
    }

    static String time(long millis) {
        long s = Math.max(0, millis / 1000);
        return s < 3600 ? String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    static String title(String name) {
        int end = name.lastIndexOf('.');
        return end > 0 && isMovie(name, null) ? name.substring(0, end) : name;
    }

    // Old history has no dimensions. Do not guess the resolution from a filename.
    static String badge(int videoWidth, String name) {
        return switch (videoWidth) {
            case 7680, 8192 -> "8K";
            case 3840, 4096 -> "4K";
            default -> extension(name);
        };
    }

    static String bytes(long n) {
        if (n <= 0) return "视频";
        if (n >= (1L << 30)) return String.format(Locale.ROOT, "%.2f GB", n / (float)(1L << 30));
        if (n >= (1L << 20)) return String.format(Locale.ROOT, "%.1f MB", n / (float)(1L << 20));
        return Math.max(1, n / 1024) + " KB";
    }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && name.length() - dot <= 6 ? name.substring(dot + 1).toUpperCase(Locale.ROOT) : "视频";
    }
}
