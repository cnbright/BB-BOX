package app.bbbox.cinema;

/** Horizontal offsets in the 1600-wide coordinate system of a single eye.
 * Positive relief is crossed disparity (in front of the calibrated plane). */
final class StereoDepth {
    static final float TITLE = 4, STATUS = 5, MENU = 6, BUTTON = 8, PANEL = 8, NOTICE = 10;
    static final float CAPTION = 3;
    private StereoDepth() {}

    static float offset(int eye, float shift, float relief) {
        return (eye == 0 ? 1 : -1) * (relief - shift * 1600);
    }

    /** Map the water at infinity to -7 and the nearest highlights to +3.
     * Generate the table once for this source resolution. */
    static float[] reliefTable(int width) {
        float[] table = new float[256];
        for (int d = 0; d < 256; d++) table[d] = (-7 + d * (10f / 255)) * (width / 1600f);
        return table;
    }

    /** Forward-project an opaque scanline. Traverse so that nearer surfaces overwrite
     * farther ones where the projection folds. Use the far sample across disocclusions. */
    static void reproject(int[] rgb, int[] depth, float[] table, int[] out, int eye) {
        int w = rgb.length;
        int step = eye == 0 ? -1 : 1;
        int start = eye == 0 ? w - 1 : 0;
        float prev = start - step * table[depth[start] & 255];
        for (int u = start; u >= 0 && u < w && step * (u - prev) < 0; u += step)
            out[u] = rgb[start];
        for (int i = start + step; i >= 0 && i < w; i += step) {
            int d0 = depth[i - step] & 255, d1 = depth[i] & 255;
            float next = i - step * table[d1];
            float span = (next - prev) * step;
            if (span > 0) {
                int u = step > 0 ? (int)Math.ceil(prev) : (int)Math.floor(prev);
                for (; step * (u - next) < 0; u += step) {
                    if (u < 0 || u >= w) continue;
                    if (span > 2) {
                        // Keep the projected foreground edge itself, then extend only water.
                        out[u] = rgb[Math.abs(u - prev) <= .5f ? i - step : i];
                    } else {
                        int t = Math.round(256 * step * (u - prev) / span);
                        int a = rgb[i - step], b = rgb[i];
                        int rb = ((a & 0xff00ff) * (256-t) + (b & 0xff00ff) * t) >>> 8;
                        int g = ((a & 0xff00) * (256-t) + (b & 0xff00) * t) >>> 8;
                        out[u] = 0xff000000 | (rb & 0xff00ff) | (g & 0xff00);
                    }
                }
            }
            prev = next;
        }
        int end = w - 1 - start;
        for (int u = end; u >= 0 && u < w && step * (u - prev) >= 0; u -= step)
            out[u] = rgb[end];
    }
}
