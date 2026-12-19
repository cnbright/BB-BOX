package app.bbbox.cinema;

import android.graphics.Bitmap;

/**
 * Shallow 3-D stage calibrated to the Abyss depth field. Back-project the resting
 * surface once. Skin the tail stock, flukes and pectorals about different pivots
 * in camera space, then perspective-project the surface for the Canvas rasterizer.
 */
final class WhaleRig {
    static final int COLS = 96, ROWS = 54, COUNT = (COLS+1)*(ROWS+1);
    private static final float FOCAL = 1450, CX = 1040, CY = 300;
    private final float[] x = new float[COUNT], y = new float[COUNT], z = new float[COUNT];
    private final float[] body = new float[COUNT], stock = new float[COUNT], fluke = new float[COUNT];
    private final float[] nearFin = new float[COUNT], farFin = new float[COUNT];

    // Coordinates use the same 1600 x 900 design space as the interface.
    WhaleRig(Bitmap depth) {
        int width = depth.getWidth(), height = depth.getHeight();
        int[] scanline = new int[width];
        for (int j=0, i=0; j<=ROWS; j++) {
            float v = 900f*j/ROWS;
            int row = Math.round((height-1f)*j/ROWS);
            depth.getPixels(scanline,0,width,0,row,width,1);
            for (int k=0; k<=COLS; k++, i++) {
                float u = 1600f*k/COLS;
                float d = (scanline[Math.round((width-1f)*k/COLS)] & 255) / 255f;
                z[i] = 1830 - 650*d;
                x[i] = (u-CX)*z[i]/FOCAL;
                y[i] = (v-CY)*z[i]/FOCAL;
                // Soft envelopes carry the water at the silhouette with the skin.
                // Keep the surface, diver, and all four borders independently anchored.
                float edge = smooth(0,87,v)*smooth(0,80,1600-u);
                float trunk = smooth(525,650,u)*smooth(0,150,v+.42f*(u-1000)+16)
                        * smooth(0,156,620-v-.36f*(u-900));
                nearFin[i] = smooth(1070,1370,u)*smooth(0,116, v-.52f*(u-1090)-154)
                        * smooth(0,114,677-v)*edge;
                farFin[i] = smooth(432,625,v)*smooth(690,825,u)*smooth(0,129,1060-u)
                        * smooth(0,110,775-v);
                body[i] = Math.max(trunk*edge, Math.max(nearFin[i],farFin[i]));
                stock[i] = smooth(1180,1480,u)*smooth(0,116,341-v)*edge;
                fluke[i] = smooth(1340,1530,u)*smooth(0,120,274-v)*edge;
            }
        }
    }

    private static float smooth(float lo, float hi, float t) {
        float u = Math.max(0, Math.min(1, (t-lo)/(hi-lo)));
        return u*u*(3-2*u);
    }

    // Clock in seconds. The fluke follows the peduncle, the two fins counterbalance
    // the roll. Every vertex is reconstructed from rest so there is no drift.
    void pose(double t, float[] vertices) {
        float glide = (float)Math.sin(.39*t);
        float lift = (float)Math.sin(.63*t+.2);
        float stroke = (float)Math.sin(1.05*t);
        float tip = (float)Math.sin(1.05*t-.83);
        float bank = (float)Math.sin(.78*t-.35);
        float pitch = .018f*stroke;
        float cameraX = 4.2f*(float)Math.sin(.37*t);
        float cameraY = 2.9f*(float)Math.cos(.51*t);
        for (int i=0; i<COUNT; i++) {
            float X=x[i], Y=y[i], Z=z[i];
            // Small-angle joint rotations in radians, weighted by skin influence.
            float rise = pitch*body[i];
            float sweep = .065f*stroke*stock[i] + .096f*tip*fluke[i];
            float fin = .059f*bank*nearFin[i], far = .047f*bank*farFin[i];
            float dx = -12*glide*body[i] - rise*Y - sweep*(Y+89) - fin*(Y-4) + far*(Y-130);
            float dy = -13*lift*body[i] + rise*X + sweep*(X-350)
                    + fin*(X-47) - far*(X+81);
            float dz = 16*body[i]*glide - .88f*fin*(X-47) + far*(Y-130) + sweep*(Y+89);
            float scale = FOCAL/(Z+dz);
            vertices[i*2] = CX + (X+dx-cameraX)*scale;
            vertices[i*2+1] = CY + (Y+dy-cameraY)*scale;
        }
    }
}
