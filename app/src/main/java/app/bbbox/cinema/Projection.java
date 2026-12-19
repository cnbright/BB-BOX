package app.bbbox.cinema;

import java.util.Locale;
import java.util.regex.Pattern;

/** All geometry is in the coordinates of one uncompressed eye, regardless of the DP mode. */
final class Projection {
    static final float ASPECT = 16f / 9f;
    static final float MIN_IPD = 52, MAX_IPD = 76, DEFAULT_IPD = 64;
    static final float MIN_ZOOM = .65f, MAX_ZOOM = 1.5f;
    static final float MIN_FOV = 42, MAX_FOV = 115;

    enum Mode {
        FLAT("2D", "2D", 0), SBS("3D 左右", "左右", 0),
        VR180("3D 左右 180°", "180°", 180), VR360("3D 左右 360°", "360°", 360);

        final String title, shortTitle;
        final int panorama;

        Mode(String title, String shortTitle, int panorama) {
            this.title = title;
            this.shortTitle = shortTitle;
            this.panorama = panorama;
        }

        boolean stereo() { return this != FLAT; }
        boolean spherical() { return panorama != 0; }
    }

    enum Output {
        AUTO("自动"), MONO("单画面"), DUAL("左右双屏");
        final String title;
        Output(String title) { this.title = title; }
    }

    enum Packing {
        AUTO("自动"), HALF("半宽左右"), FULL("全宽左右");
        final String title;
        Packing(String title) { this.title = title; }
    }

    private static final Pattern SBS = Pattern.compile("(?i)(?:^|[^a-z0-9])(?:[hf]?sbs|3d[- ._]?lr|half[- ._]?sbs|full[- ._]?sbs)(?:$|[^a-z0-9])");
    private static final Pattern VR180 = Pattern.compile("(?i)(?:^|[^a-z0-9])(?:vr[- ._]?)?180(?:°|deg)?(?:$|[^a-z0-9])");
    private static final Pattern VR360 = Pattern.compile("(?i)(?:^|[^a-z0-9])(?:vr[- ._]?)?360(?:°|deg)?(?:$|[^a-z0-9])");

    static Mode detect(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        boolean split = SBS.matcher(lower).find() || lower.contains("左右") || lower.contains("3dsbs");
        boolean vr = lower.contains("vr") || lower.contains("3d") || lower.contains("全景");
        if ((split || vr) && VR360.matcher(lower).find()) return Mode.VR360;
        if ((split || vr) && VR180.matcher(lower).find()) return Mode.VR180;
        return split ? Mode.SBS : Mode.FLAT;
    }

    Mode mode = Mode.FLAT;
    Output output = Output.AUTO;
    Packing packing = Packing.AUTO;
    float ipd = DEFAULT_IPD, zoom = 1, fov = 85, yaw, pitch, roll, videoAspect = ASPECT;
    boolean swap;
    GtMotion.Pose head = GtMotion.Pose.CENTER;

    void setMode(Mode value) {
        mode = value;
        recenter();
    }

    void recenter() { yaw = 0; pitch = 0; roll = 0; }

    void pan(float degreesX, float degreesY) {
        yaw = mode == Mode.VR180 ? clamp(yaw + degreesX, -90, 90)
                : wrap(yaw + degreesX);
        pitch = clamp(pitch + degreesY, -89, 89);
    }

    void setIpd(float mm) {
        ipd = Math.round(clamp(mm, MIN_IPD, MAX_IPD) * 2) / 2f;
    }

    void setScale(float value) {
        if (mode.spherical()) fov = clamp(value, MIN_FOV, MAX_FOV);
        else zoom = clamp(value, MIN_ZOOM, MAX_ZOOM);
    }

    float scale() { return mode.spherical() ? fov : zoom; }

    String scaleText() {
        return mode.spherical() ? Math.round(fov) + "°" : Math.round(zoom * 100) + "%";
    }

    String ipdText() {
        return String.format(Locale.ROOT, "%.1f mm", ipd);
    }

    // Only external display reports update this state. A hotplug can insert a phone
    // preview between two presentations and even change Android's display ID.
    private boolean followsSignal, wideSignal, phoneFallback;

    boolean externalSignal(int width, int height) {
        if (width <= 0 || height <= 0) return false;
        phoneFallback = false;
        boolean wide = width >= height * 2.9f;
        boolean returnedTo2D = wideSignal && !wide;
        wideSignal = wide;
        followsSignal |= wide;
        // Release an old "左右双屏" lock exactly once on a physical downshift.
        // Repeated normal-size notifications must respect subsequent manual changes.
        if (returnedTo2D && output == Output.DUAL) output = Output.AUTO;
        return returnedTo2D;
    }

    void disconnected() { phoneFallback = true; }

    void selectOutput(Output choice) {
        output = choice;
        if (choice == Output.DUAL) phoneFallback = false;
    }

    /** Fixed-width glasses retain automatic half-SBS support until a wide mode is seen. */
    boolean dual(float outputAspect) {
        if (phoneFallback) return false;
        if (output == Output.DUAL) return true;
        if (output == Output.MONO) return false;
        if (followsSignal) return wideSignal;
        return mode.stereo() || outputAspect >= 2.9f;
    }

    /** Software convergence shift, not a measurement of the optical lens spacing. */
    float shift() { return (ipd - DEFAULT_IPD) * .0025f; }

    float movieAspect() {
        if (mode != Mode.SBS) return videoAspect;
        boolean full = packing == Packing.FULL || (packing == Packing.AUTO && videoAspect >= 2.6f);
        return full ? videoAspect / 2f : videoAspect;
    }

    Frame frame(float outputAspect) {
        GtMotion.Pose pose = mode.spherical() ? head : GtMotion.Pose.CENTER;
        return new Frame(dual(outputAspect), mode, movieAspect(), shift(), swap, zoom, fov,
                wrap(yaw + pose.yaw()), clamp(pitch + pose.pitch(), -89.9f, 89.9f), roll + pose.roll());
    }

    /** Immutable snapshot passed across the UI and GL threads. */
    record Frame(boolean dual, Mode mode, float aspect, float shift, boolean swap,
                 float zoom, float fov, float yaw, float pitch, float roll) {
        int sourceEye(int eye) {
            return mode.stereo() ? (swap ? 1 - eye : eye) : -1;
        }
        float offset(int eye) { return dual ? (eye == 0 ? -shift : shift) : 0; }
        float fitX() { return zoom * Math.min(1f, aspect / ASPECT); }
        float fitY() { return zoom * Math.min(1f, ASPECT / aspect); }
    }

    static float wrap(float a) { return ((a + 180) % 360 + 360) % 360 - 180; }
    static float clamp(float value, float low, float high) { return Math.max(low, Math.min(high, value)); }
}
