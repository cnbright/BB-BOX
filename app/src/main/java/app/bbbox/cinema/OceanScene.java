package app.bbbox.cinema;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.Random;

/** A single animation clock and pose shared by the handset and both eyes on the UI thread. */
final class OceanScene {
    private static final int MOTES = 100;
    private final float[] vertices = new float[WhaleRig.COUNT*2];
    private final Paint texture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF(0,0,1600,900);
    private final float[] x = new float[MOTES], y = new float[MOTES], depth = new float[MOTES];
    private final RadialGradient shaft = new RadialGradient(0,0,1,
            new int[]{0x5ce3fdff,0x3556ddff,0x000fbeff},new float[]{0,.32f,1}, Shader.TileMode.CLAMP);
    private double seconds;
    private long previous;
    private WhaleRig current;

    OceanScene() {
        Random random = new Random(0xBB071);
        for (int i=0; i<MOTES; i++) {
            x[i]=random.nextFloat()*1600;
            y[i]=random.nextFloat()*970;
            depth[i]=random.nextFloat();
        }
    }

    void advance(Abyss art, long now) {
        if (art == null) return;
        // Do not jump ahead when returning from a film or the background.
        if (previous != 0) seconds += Math.min(100,now-previous)*.001;
        previous = now;
        current = art.rig();
        current.pose(seconds,vertices);
    }

    void draw(Canvas c, Bitmap image, int eye, float shift) {
        c.save();
        float dx = eye < 0 ? 0 : StereoDepth.offset(eye,shift,0);
        float bleed = 1 + (Math.abs(dx)+10)/800;
        c.translate(dx,0);
        c.scale(bleed,bleed,800,450);
        if (current == null) c.drawBitmap(image,null,bounds,texture);
        else c.drawBitmapMesh(image,WhaleRig.COLS,WhaleRig.ROWS,vertices,0,null,0,texture);
        int side = eye < 0 ? 0 : eye == 0 ? 1 : -1;
        beams(c,side);
        plankton(c,side);
        c.restore();
    }

    private void beams(Canvas c, int side) {
        light.setShader(shaft);
        for (int i=0; i<7; i++) {
            double phase = i*2.4 + seconds*(.42+.037*i);
            float sway = (float)Math.sin(phase);
            c.save();
            c.translate(1148+(i-3)*47+8*sway-4*side,0);
            c.rotate((3-i)*9 + 4 + 3*sway);
            c.scale(20+13*(i%3),565+70*(i%4));
            light.setAlpha((int)(62+36*Math.cos(phase+1.2)));
            c.drawCircle(0,0,1,light);
            c.restore();
        }
        light.setShader(null);
    }

    private void plankton(Canvas c, int side) {
        for (int i=0; i<MOTES; i++) {
            float z = depth[i];
            double phase = 2*i + seconds*(.32+.23*z);
            float px = x[i] + 24*(float)Math.sin(phase) + side*(z*9-6);
            float py = 935 - (float)((y[i]+seconds*(7+18*z))%970);
            float r = .55f+z*z*1.95f;
            int alpha=(int)((.54+.38*Math.cos(phase*1.67))*(58+z*122));
            if (px<600) alpha/=3;
            light.setColor(0x009bebff | ((alpha/8)<<24));
            c.drawCircle(px,py,r*2.6f,light);
            light.setColor(0x00c3f9ff | (alpha<<24));
            c.drawCircle(px,py,r,light);
        }
        // The diver's exhalation starts at the mask and disperses near the light.
        for (int i=0; i<14; i++) {
            float age=(float)((seconds*.196+i*.071+Math.sin(i*6.02)*.032)%1);
            float px=1088 + side*2 + age*(21+14*(float)Math.cos(i*5.8+age*10));
            float py=601 - 157*age*age - 34*age;
            float r=(1+i%3*.56f)*(.75f+age);
            int alpha=(int)(150*Math.sin(age*Math.PI));
            light.setColor(0x00b3f5ff | ((alpha/2)<<24));
            c.drawCircle(px,py,r,light);
            light.setColor(0x00eeffff | (alpha<<24));
            c.drawCircle(px-r*.28f,py-r*.46f,.46f*r,light);
        }
    }
}
