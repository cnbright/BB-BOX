package app.bbbox.cinema;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import static app.bbbox.cinema.Art.*;

/** Relative, single-finger pointer and two-finger scroll/pinch surface. Coordinates are in dp. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed explicitly with a controller, never inflated from XML.
final class TouchPad extends View {
    private final MainActivity app;
    private final Art a = new Art();
    private final float d;
    private final int slop;
    private boolean moved, multi, held, down, pinching;
    private float originX, originY, lastX, lastY, oldSpan, startSpan;
    private float startCenterX, startCenterY, startIpd;
    private long startPosition;
    private boolean multiActive;
    private LinearGradient surface;
    private RadialGradient glow;
    private float[] dots = new float[0];
    private int dotCount;
    private final Runnable longPress;

    TouchPad(MainActivity app) {
        super(app);
        this.app = app;
        d = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(app).getScaledTouchSlop();
        setClickable(true);
        setContentDescription("触控板，单指移动，轻触确认，双指滚动，长按返回");
        longPress = () -> {
            if (down && !multi && !moved) {
                held = true;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                app.back();
            }
        };
    }

    @Override protected void onSizeChanged(int width, int height, int oldw, int oldh) {
        float w=width/d, h=height/d, cx=w*.5f, cy=h*.5f;
        if (w < 1 || h < 1) return;
        surface = new LinearGradient(w*.24f,0,w*.76f,h*.88f,0xff102545,0xff0a152d,Shader.TileMode.CLAMP);
        glow = new RadialGradient(cx,cy,Math.max(w,h)*.58f,0x8012365f,0x0012365f,Shader.TileMode.CLAMP);
        // Cache points so moving the pointer only needs a single grid draw.
        dotCount = 0;
        dots = new float[2*((int)(w/22)+1)*((int)(h/22)+1)];
        int rows = (int)((cy-14)/22), cols = (int)((cx-12)/22);
        for (int row=-rows; row<=rows; row++) {
            for (int col=-cols; col<=cols; col++) {
                float x=cx+22*col, y=cy+22*row;
                if (h>=240 && y<52 && x<116) continue;
                if (Math.abs(x-cx)<118 && Math.abs(y-cy)<(h>=166 ? 86 : 42)) continue;
                dots[dotCount++]=x;
                dots[dotCount++]=y;
            }
        }
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth()/d, h=getHeight()/d;
        if (w < 1 || h < 1) return;
        c.save();
        c.scale(d,d);
        float radius = h<170 ? 22 : 32;
        Paint lighting = a.fill(WHITE);
        lighting.setShader(surface);
        c.drawRoundRect(0,0,w,h,radius,radius,lighting);
        lighting.setShader(glow);
        c.drawRoundRect(0,0,w,h,radius,radius,lighting);
        a.edge(c,.6f,.6f,w-1.2f,h-1.2f,radius,down ? 0xa17fe8ff : 0x4897cfff,1.2f);
        if (dotCount>0) c.drawPoints(dots,0,dotCount,a.stroke(0x31b1e0ff,2));
        float cx=w*.5f, cy=h*.5f;
        if (h>=240) {
            a.icon(c,app.route.external() ? Icon.GLASSES : Icon.PHONE,34,31,22,0xffa2c4e7);
            a.label(c,"触控板",53,31,15,0xffa2c4e7,MEDIUM);
        }
        if (down) {
            // Keep the feedback ring within the pad's rounded corners.
            float r = Math.max(0,Math.min(28,Math.min(Math.min(lastX/d,w-lastX/d),Math.min(lastY/d,h-lastY/d))));
            if (r>1) c.drawCircle(lastX/d,lastY/d,r,a.fill(0x287fe8ff));
            if (r>4) c.drawCircle(lastX/d,lastY/d,Math.min(12,r-1),a.stroke(0xc47fe8ff,1.5f));
        } else if (h>66) {
            boolean pano = app.panning();
            boolean calibrate = app.panel == MainActivity.Panel.CALIBRATION;
            boolean large = h>=240;
            boolean showIcon = h>=166;
            if (showIcon) {
                float ly=cy-(large ? 37 : 28);
                float r=large ? 37 : 27;
                c.drawCircle(cx,ly,r+20,a.fill(0x0470d7ff));
                c.drawCircle(cx,ly,r+10,a.fill(0x0870d7ff));
                c.drawCircle(cx,ly,r,a.fill(0x1c519cdd));
                c.drawCircle(cx,ly,r,a.stroke(0x5e98f1ff,1));
                a.icon(c,calibrate ? Icon.EYE : pano ? Icon.TARGET : Icon.POINTER,cx,ly,large ? 31 : 25,MINT);
            }
            float ty = showIcon ? cy+(large ? 36 : 24) : cy-13;
            String label = calibrate ? "双指滑动调瞳距" : pano ? "滑动环视" : "单指移动  ·  轻触确认";
            String tip = calibrate ? "点下方对勾完成  ·  长按退出" : pano ? "轻触显示菜单  ·  双指捏合缩放"
                    : app.inMovie() ? "双指捏合缩放  ·  长按返回" : "双指滚动  ·  长按返回";
            a.write(c,label,cx,ty,Math.min(large ? 19 : 16,(w-18)/10),WHITE,HEAVY,Paint.Align.CENTER,w-18);
            a.write(c,tip,cx,ty+(large ? 34 : 26),Math.min(large ? 16 : 13,(w-18)/14),
                    0xffa8bdd7,MEDIUM,Paint.Align.CENTER,w-18);
        }
        c.restore();
    }

    private static float span(MotionEvent e) {
        return (float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                down = true;
                moved = held = multi = multiActive = pinching = false;
                originX = lastX = e.getX();
                originY = lastY = e.getY();
                postDelayed(longPress,ViewConfiguration.getLongPressTimeout()+70L);
            }
            case MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.getPointerCount() != 2 || multi) return true;
                multi = multiActive = true;
                removeCallbacks(longPress);
                lastX = (e.getX(0)+e.getX(1))*.5f;
                lastY = (e.getY(0)+e.getY(1))*.5f;
                startCenterX = lastX;
                startCenterY = lastY;
                startIpd = app.projection.ipd;
                startPosition = app.playback.position();
                startSpan = oldSpan = span(e);
            }
            case MotionEvent.ACTION_MOVE -> {
                if (held) return true;
                if (multiActive && e.getPointerCount() == 2) {
                    float nx = (e.getX(0)+e.getX(1))*.5f;
                    float ny = (e.getY(0)+e.getY(1))*.5f;
                    float s = span(e);
                    float x = (nx-startCenterX)/d, y = (ny-startCenterY)/d;
                    Projection p = app.projection;
                    if (!pinching && (app.inMovie() || app.panel == MainActivity.Panel.PICTURE)
                            && app.panel != MainActivity.Panel.CALIBRATION && Math.abs(s-startSpan) > slop*2) {
                        pinching = true;
                        app.finishSeek(false);
                        oldSpan = startSpan;
                    }
                    if (pinching) {
                        if (oldSpan > slop) app.zoomBy(s/oldSpan);
                    } else if (app.panel != MainActivity.Panel.NONE) {
                        // Quantize the displacement of the gesture, not individual
                        // samples. This preserves slow drags on 120 Hz screens.
                        float previous = p.ipd;
                        p.setIpd(startIpd + (Math.abs(x) > Math.abs(y) ? x : -y) / 12f);
                        if (p.ipd != previous) app.pictureChanged();
                    } else if (!app.inMovie()) {
                        app.browser.scroll((lastY-ny)/d);
                    } else if (p.mode.spherical()) {
                        p.pan((lastX-nx)*p.fov/(320*d), (ny-lastY)*p.fov/(320*d));
                        app.refresh();
                    } else if (Math.abs(x) > Math.max(7, Math.abs(y))) {
                        app.previewSeek(startPosition + Math.round(x*240));
                    }
                    oldSpan = s;
                    lastX = nx; lastY = ny;
                } else if (!multi) {
                    float nx = e.getX(), ny=e.getY();
                    if (!moved && Math.hypot(nx-originX,ny-originY)>slop) {
                        moved = true;
                        removeCallbacks(longPress);
                    }
                    if (moved) {
                        app.remote.showPointer();
                        app.move((nx-lastX)/d,(ny-lastY)/d);
                        lastX=nx; lastY=ny;
                    }
                }
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                if (multiActive && e.getActionIndex() < 2) {
                    multiActive = false;
                    app.finishSeek(!pinching);
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                down = multiActive = false;
                if (multi) app.finishSeek(!pinching && e.getActionMasked() == MotionEvent.ACTION_UP);
                removeCallbacks(longPress);
                if (!held && !moved && !multi && e.getActionMasked() == MotionEvent.ACTION_UP)
                    performClick();
            }
            default -> { }
        }
        invalidate();
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        app.remote.showPointer();
        app.press();
        return true;
    }
}
