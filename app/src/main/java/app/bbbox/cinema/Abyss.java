package app.bbbox.cinema;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** One cached stereo pair per activity, generated off the render thread.
 * Both eyes and the original single-view texture share a 3-D rig. */
record Abyss(Bitmap left, Bitmap right, WhaleRig rig) {
    static Abyss render(Resources resources, Bitmap source) {
        Bitmap z = BitmapFactory.decodeResource(resources, R.drawable.abyss_depth);
        int w = source.getWidth(), h = source.getHeight();
        if (z == null || z.getWidth() != w || z.getHeight() != h)
            throw new IllegalStateException("Abyss depth and color dimensions must match");
        Bitmap left = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Bitmap right = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        float[] table = StereoDepth.reliefTable(w);
        int[] colors = new int[w], depth = new int[w], projected = new int[w];
        try {
            for (int y = 0; y < h; y++) {
                if (Thread.currentThread().isInterrupted()) return null;
                source.getPixels(colors, 0, w, 0, y, w, 1);
                z.getPixels(depth, 0, w, 0, y, w, 1);
                StereoDepth.reproject(colors, depth, table, projected, 0);
                left.setPixels(projected, 0, w, 0, y, w, 1);
                StereoDepth.reproject(colors, depth, table, projected, 1);
                right.setPixels(projected, 0, w, 0, y, w, 1);
            }
            return new Abyss(left, right, new WhaleRig(z));
        } finally {
            z.recycle();
        }
    }
}
