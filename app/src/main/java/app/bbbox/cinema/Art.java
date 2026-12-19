package app.bbbox.cinema;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

/** Shared icon paths, type and colors. All icons use a 24-unit canvas. */
final class Art {
    static final int INK = 0xff041737, BG = 0xff050d21, PANEL = 0xff101f3b;
    static final int WHITE = 0xfff5fbff, MUTED = 0xffb6c7de, FAINT = 0xff8da4c4;
    static final int MINT = 0xff7fe8ff, SKY = 0xff89bdff, SAND = 0xffffc38f;
    static final int GLASS = 0xcf142849, LINE = 0x40c6e8ff;
    private static final Typeface WORDMARK = Typeface.create("sans-serif-black", Typeface.NORMAL);
    static final Typeface NORMAL = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface HEAVY = Typeface.create("sans-serif", Typeface.BOLD);

    enum Icon {
        BRAND, FOLDER, SERVER, CLOCK, HISTORY, ADD, VIDEO, PLAY, PAUSE, PREV, NEXT, BACK, CLOSE, DOWN, UP,
        CHECK, REFRESH, DELETE, SLIDERS, TARGET, GLASSES, PHONE, POINTER, REWIND, FORWARD,
        CUBE, HOME, FULL, EXIT, EYE, SWAP, MINUS, MORE, SUN, MOON, VOLUME, TOUCH, HELP, MUSIC
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    Paint fill(int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        return paint;
    }

    Paint stroke(int color, float width) {
        fill(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        return paint;
    }

    void box(Canvas c, float x, float y, float w, float h, float r, int color) {
        c.drawRoundRect(x, y, x+w, y+h, r, r, fill(color));
    }

    void edge(Canvas c, float x, float y, float w, float h, float r, int color, float thickness) {
        c.drawRoundRect(x, y, x+w, y+h, r, r, stroke(color, thickness));
    }

    void gradient(Canvas c, float x, float y, float w, float h, float r, int start, int end, boolean horizontal) {
        if (w <= 0 || h <= 0) return;
        fill(0xffffffff).setShader(new LinearGradient(x, y, horizontal ? x+w : x,
                horizontal ? y : y+h, start, end, Shader.TileMode.CLAMP));
        c.drawRoundRect(x, y, x+w, y+h, r, r, paint);
        paint.setShader(null);
    }

    void line(Canvas c, float x, float y, float x2, float y2, int color, float width) {
        c.drawLine(x, y, x2, y2, stroke(color, width));
    }

    void label(Canvas c, String value, float x, float mid, float size, int color, Typeface face) {
        write(c, value, x, mid, size, color, face, Paint.Align.LEFT, 0);
    }

    void middle(Canvas c, String value, float x, float mid, float size, int color, Typeface face) {
        write(c, value, x, mid, size, color, face, Paint.Align.CENTER, 0);
    }

    void right(Canvas c, String value, float x, float mid, float size, int color, Typeface face) {
        write(c, value, x, mid, size, color, face, Paint.Align.RIGHT, 0);
    }

    float width(String value, float size, Typeface face) {
        text.setTypeface(face);
        text.setTextSize(size);
        return text.measureText(value);
    }

    void write(Canvas c, String value, float x, float mid, float size, int color,
               Typeface face, Paint.Align align, float max) {
        text.setColor(color);
        text.setTypeface(face);
        text.setTextSize(size);
        text.setTextAlign(align);
        if (max > 0 && text.measureText(value) > max)
            value = TextUtils.ellipsize(value, text, max, TextUtils.TruncateAt.END).toString();
        c.drawText(value, x, mid - (text.ascent()+text.descent())*.5f, text);
    }

    void brand(Canvas c, String name, float x, float mid, float height, float maxWidth) {
        text.setLetterSpacing(.015f);
        if (maxWidth > 0) {
            text.setTypeface(WORDMARK);
            text.setTextSize(height * .76f);
            float width = height * 1.21f + text.measureText(name);
            if (width > maxWidth) height *= maxWidth / width;
        }
        icon(c, Icon.BRAND, x + height * .5f, mid, height, MINT);
        label(c, name, x + height * 1.21f, mid, height * .76f, WHITE, WORDMARK);
        text.setLetterSpacing(0);
    }

    private void points(Canvas c, Paint p, boolean closed, float... xy) {
        path.rewind();
        path.moveTo(xy[0],xy[1]);
        for (int i=2; i<xy.length; i+=2) path.lineTo(xy[i],xy[i+1]);
        if (closed) path.close();
        c.drawPath(path, p);
    }

    private void arc(Canvas c, float l, float t, float r, float b, float a, float sweep, Paint p) {
        rect.set(l,t,r,b);
        c.drawArc(rect,a,sweep,false,p);
    }

    void icon(Canvas c, Icon which, float cx, float cy, float size, int color) {
        c.save();
        c.translate(cx-size*.5f,cy-size*.5f);
        c.scale(size/24,size/24);
        Paint p = stroke(color,1.8f);
        switch (which) {
            case BRAND -> {
                path.rewind();
                path.moveTo(2,4);
                path.quadTo(2,1,4.7f,2.4f);
                path.lineTo(19.6f,10.4f);
                path.quadTo(22.4f,12,19.6f,13.6f);
                path.lineTo(4.7f,21.6f);
                path.quadTo(2,23,2,20);
                path.close();
                path.moveTo(7,8);
                path.lineTo(7,16);
                path.lineTo(14.3f,12);
                path.close();
                c.drawPath(path,fill(color));
                points(c,fill(WHITE),true,17,0,18.3f,3.7f,22,5,18.3f,6.3f,17,10,15.7f,6.3f,12,5,15.7f,3.7f);
            }
            case FOLDER -> {
                path.rewind();
                path.moveTo(2,6);
                path.quadTo(2,4,4,4);
                path.lineTo(9,4);
                path.lineTo(11.5f,6.5f);
                path.lineTo(20,6.5f);
                path.quadTo(22,6.5f,22,8.5f);
                path.lineTo(22,18);
                path.quadTo(22,20,20,20);
                path.lineTo(4,20);
                path.quadTo(2,20,2,18);
                path.close();
                c.drawPath(path,p);
                c.drawLine(2,10,22,10,p);
            }
            case SERVER -> {
                for (int y: new int[]{3,14}) {
                    c.drawRoundRect(2,y,22,y+7,2,2,p);
                    c.drawPoint(6,y+3.5f,p);
                    c.drawPoint(9.5f,y+3.5f,p);
                    c.drawLine(15,y+3.5f,18.2f,y+3.5f,p);
                }
            }
            case HISTORY -> {
                arc(c,3,3,21,21,203,310,p);
                points(c,p,false,2,4.5f,2,10,7.5f,10);
                points(c,p,false,12,7,12,12,16,14.6f);
            }
            case CLOCK -> {
                c.drawCircle(12,12,9.3f,p);
                points(c,p,false,12,6.6f,12,12,16,14.4f);
            }
            case ADD -> { c.drawLine(4,12,20,12,p); c.drawLine(12,4,12,20,p); }
            case MINUS -> c.drawLine(4,12,20,12,p);
            case VIDEO -> {
                c.drawRoundRect(2,4,22,20,3,3,p);
                points(c,fill(color),true,10,8,16,12,10,16);
            }
            case PLAY -> {
                path.rewind();
                path.moveTo(5,4.7f); path.quadTo(5,1.9f,7.5f,3.4f);
                path.lineTo(20,10.6f); path.quadTo(22.5f,12,20,13.4f);
                path.lineTo(7.5f,20.6f); path.quadTo(5,22.1f,5,19.3f); path.close();
                c.drawPath(path,fill(color));
            }
            case PAUSE -> {
                c.drawRoundRect(5,3,10,21,1.5f,1.5f,fill(color));
                c.drawRoundRect(14,3,19,21,1.5f,1.5f,paint);
            }
            case PREV -> points(c,p,false,15.3f,5,8.3f,12,15.3f,19);
            case NEXT -> points(c,p,false,8.7f,5,15.7f,12,8.7f,19);
            case BACK -> { points(c,p,false,10,5,3,12,10,19); c.drawLine(3,12,21,12,p); }
            case CLOSE -> { c.drawLine(5,5,19,19,p); c.drawLine(19,5,5,19,p); }
            case DOWN -> points(c,p,false,5,8,12,15,19,8);
            case UP -> points(c,p,false,5,16,12,9,19,16);
            case CHECK -> points(c,p,false,4,12,10,18,20,6);
            case REFRESH -> {
                arc(c,3,3,21,21,-54,298,p);
                points(c,p,false,14.5f,2,19,5.5f,14,8.2f);
            }
            case DELETE -> {
                c.drawLine(3,6,21,6,p);
                points(c,p,false,9,5,9,3,15,3,15,5);
                points(c,p,false,5.5f,6,6.5f,21,17.5f,21,18.5f,6);
                c.drawLine(10,10,10,17,p);
                c.drawLine(14,10,14,17,p);
            }
            case SLIDERS -> {
                for (int i=0; i<3; i++) {
                    float x = i==1 ? 16 : 8;
                    float y = 5+i*7;
                    c.drawLine(2.5f,y,x-2.6f,y,p);
                    c.drawCircle(x,y,2.4f,p);
                    c.drawLine(x+2.6f,y,21.5f,y,p);
                }
            }
            case TARGET -> {
                c.drawCircle(12,12,8,p);
                c.drawCircle(12,12,2,p);
                for(int i=0;i<4;i++) { c.drawLine(12,1,12,5,p); c.rotate(90,12,12); }
            }
            case GLASSES -> {
                path.rewind();
                path.moveTo(2,8); path.quadTo(2,6,5,6); path.lineTo(19,6); path.quadTo(22,6,22,8);
                path.lineTo(21,15); path.quadTo(21,18,18,18); path.lineTo(16,18);
                path.cubicTo(13,18,14,14.3f,12,14.3f); path.cubicTo(10,14.3f,11,18,8,18);
                path.lineTo(6,18); path.quadTo(3,18,3,15); path.close();
                c.drawPath(path,p);
                c.drawLine(2.4f,9.6f,21.6f,9.6f,p);
            }
            case PHONE -> { c.drawRoundRect(5.5f,2,18.5f,22,2.7f,2.7f,p); c.drawLine(10,18,14,18,p); }
            case POINTER -> points(c,fill(color),true,3,3,21,10.7f,13.6f,13.6f,10.7f,21);
            case REWIND, FORWARD -> {
                if (which == Icon.FORWARD) c.scale(-1,1,12,12);
                arc(c,3,4,21,22,212,307,p);
                points(c,p,false,10,1,6.5f,4.5f,10,8);
                if (which == Icon.FORWARD) c.scale(-1,1,12,12);
                middle(c,"10",12,13,8.3f,color,HEAVY);
            }
            case CUBE -> {
                points(c,p,true,12,2,21,7,21,17,12,22,3,17,3,7);
                points(c,p,false,3,7,12,12,21,7);
                c.drawLine(12,12,12,22,p);
            }
            case HOME -> {
                points(c,p,true,3,10,12,2.5f,21,10,21,21,14.5f,21,14.5f,14,9.5f,14,9.5f,21,3,21);
            }
            case FULL, EXIT -> {
                for(int i=0;i<4;i++) {
                    if (which == Icon.FULL) points(c,p,false,3,9,3,3,9,3);
                    else points(c,p,false,3,9,9,9,9,3);
                    c.rotate(90,12,12);
                }
            }
            case EYE -> {
                path.rewind(); path.moveTo(1,12);
                path.cubicTo(6,2,18,2,23,12); path.cubicTo(18,22,6,22,1,12);
                c.drawPath(path,p); c.drawCircle(12,12,3.7f,p);
            }
            case SWAP -> {
                for (int i=0;i<2;i++) { points(c,p,false,3,7,21,7,17,3); c.rotate(180,12,12); }
            }
            case MORE -> {
                for(int i=0;i<3;i++) c.drawCircle(5+i*7,12,1.65f,fill(color));
            }
            case MOON -> {
                path.rewind();
                path.moveTo(10,3); path.cubicTo(-3,7,4,27,17,20); path.lineTo(21,16);
                path.cubicTo(12,19,6,10,10,3); c.drawPath(path,p);
            }
            case SUN -> {
                c.drawCircle(12,12,5,p);
                for (int i=0; i<8; i++) { c.drawLine(12,1,12,3,p); c.rotate(45,12,12); }
            }
            case VOLUME -> {
                points(c,p,true,2,9,6,9,11,4,11,20,6,15,2,15);
                arc(c,6,6,18,18,-46,92,p); arc(c,2,2,22,22,-48,96,p);
            }
            case TOUCH -> {
                c.drawRoundRect(3,3,21,21,3,3,p);
                c.drawLine(3,15,21,15,p); c.drawLine(12,15,12,21,p);
            }
            case HELP -> {
                c.drawCircle(12,12,9.5f,p);
                path.rewind(); path.moveTo(9,9); path.cubicTo(10,4,18,8,13.5f,11.2f);
                path.quadTo(12,12,12,14); c.drawPath(path,p); c.drawPoint(12,17,p);
            }
            case MUSIC -> {
                points(c,p,false,9,18,9,6,20,3,20,15);
                c.drawOval(2,15,9,21,p); c.drawOval(13,12,20,18,p);
            }
        }
        c.restore();
    }
}
