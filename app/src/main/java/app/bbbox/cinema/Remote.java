package app.bbbox.cinema;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import java.util.IdentityHashMap;
import java.util.Map;

import static app.bbbox.cinema.Art.*;

/** The handset has its own layout, gestures and controls, independent of presentation density. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed explicitly with a controller, never inflated from XML.
final class Remote extends ViewGroup {
    private static final int ROUND = 0, PRIMARY = 1, TAB = 2, STATUS = 3, OUTPUT = 4;
    private final MainActivity app;
    private final float d;
    private final Art art = new Art();
    private final Map<View,Rect> bounds = new IdentityHashMap<>();
    private final FrameLayout preview;
    private final TouchPad pad;
    private final Button status, output, extra, back, prev, play, next, center, local, lan, format, settings, full;
    private final SeekBar seek;
    private final Now now;
    private final Rect safe = new Rect();
    private boolean expanded, manuallySmall, scrubbing, bufferingAfterScrub, lastPlayingLayout;
    private boolean lastExternal;
    private float headerX, headerY;
    private RadialGradient actionGlow;
    private long pointerUntil;
    private boolean lastPan;
    private MainActivity.Panel lastPanel;

    Remote(MainActivity app) {
        super(app);
        this.app = app;
        d = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setBackgroundColor(BG);
        preview = new FrameLayout(app);
        preview.setClipToOutline(true);
        addView(preview);
        pad = new TouchPad(app);
        addView(pad);
        now = new Now();
        addView(now);
        seek = new SeekBar(app);
        seek.setMax(10000);
        seek.setContentDescription("播放进度");
        seek.setProgressTintList(ColorStateList.valueOf(MINT));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0xff30415e));
        seek.setThumbTintList(ColorStateList.valueOf(MINT));
        seek.setPadding(px(8),0,px(8),0);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) now.invalidate();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                scrubbing = true;
                app.beginPhoneScrub();
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                app.playback.seek(app.playback.duration()*bar.getProgress()/bar.getMax());
                scrubbing = false;
                bufferingAfterScrub = app.route.external() && app.playback.loading();
                if (app.route.external()) updateProgress();
                else app.showControls();
            }
        });
        addView(seek);

        status = button(STATUS,Icon.PHONE,"手机预览",app.sheets::connection);
        output = button(OUTPUT,Icon.GLASSES,"切到 3D",app::toggleOutput);
        extra = button(ROUND,Icon.HELP,"连接帮助",() -> {
            if (app.route.external()) app.dim(true);
            else app.sheets.help();
        });
        back = button(ROUND,Icon.BACK,"返回",app::back);
        prev = button(ROUND,Icon.PREV,"上一页",() -> step(-1));
        play = button(PRIMARY,Icon.CHECK,"确认",() -> {
            if (app.panel == MainActivity.Panel.CALIBRATION) app.back();
            else if (app.inMovie() && app.panel == MainActivity.Panel.NONE) app.togglePlay();
            else app.press();
        });
        next = button(ROUND,Icon.NEXT,"下一页",() -> step(1));
        center = button(ROUND,Icon.TARGET,"回正",app::recenter);
        local = button(TAB,Icon.FOLDER,"本地视频",app.sheets::local);
        lan = button(TAB,Icon.SERVER,"局域网",app.sheets::network);
        format = button(TAB,Icon.CUBE,"播放格式",app.sheets::formats);
        settings = button(TAB,Icon.SLIDERS,"画面设置",app.sheets::picture);
        full = button(ROUND,Icon.FULL,"放大预览",() -> expand(!expanded));
        setOnApplyWindowInsetsListener((v,insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                safe.set(b.left,b.top,b.right,b.bottom);
            } else safe.set(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            requestLayout();
            return insets;
        });
    }

    private int px(float dp) { return Math.round(dp*d); }

    private Button button(int style, Icon icon, String label, Runnable action) {
        Button b = new Button(style,icon,label);
        b.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            action.run();
        });
        addView(b);
        return b;
    }

    private void step(int sign) {
        if (app.panel == MainActivity.Panel.CALIBRATION) {
            app.projection.setIpd(app.projection.ipd + sign*.5f);
            app.pictureChanged();
        } else if (!app.inMovie() && app.browser.home()) {
            if (sign < 0) app.visit(Browser.Section.HISTORY);
            else app.calibrate();
        } else app.skip(sign*10);
    }

    void preview(CinemaStage stage) {
        preview.removeAllViews();
        if (stage != null) preview.addView(stage, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));
        adapt();
    }

    boolean isExpanded() { return expanded; }

    void expand(boolean yes) {
        expanded = yes && !app.route.external();
        manuallySmall = !expanded;
        applyStyle();
    }

    void adapt() {
        if (app.route.external() || app.dimmed) expanded = false;
        else if (getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
            expanded = !manuallySmall;
        else {
            expanded = false;
            manuallySmall = false;
        }
        applyStyle();
    }

    private void applyStyle() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xff000000);
        shape.setCornerRadius(expanded ? 0 : px(18));
        preview.setBackground(shape);
        full.set(expanded ? Icon.EXIT : Icon.FULL, expanded ? "收起预览" : "放大预览");
        app.updateSystemBars(expanded || app.dimmed);
        setBackgroundColor(expanded || app.dimmed ? 0xff000000 : BG);
        requestLayout();
        invalidate();
    }

    boolean pointerVisible() { return SystemClock.uptimeMillis() < pointerUntil; }

    void showPointer() {
        if (app.route.external()) return;
        if (!pointerVisible()) postDelayed(this::expirePointer,3200);
        pointerUntil = SystemClock.uptimeMillis() + 3060;
    }

    private void expirePointer() {
        if (pointerVisible()) postDelayed(this::expirePointer,1000);
        else if (app.route.stage != null) app.route.stage.hud.invalidate();
    }

    boolean seekingOnPhone() { return scrubbing || bufferingAfterScrub; }

    void updateProgress() {
        if (!app.inMovie() || scrubbing) return;
        long duration = app.playback.duration();
        seek.setProgress(duration == 0 ? 0 : (int)(app.shownPosition() * seek.getMax() / duration));
        now.invalidate();
    }

    void update() {
        boolean external = app.route.external();
        // Stop suppressing the external spinner once this seek finishes. A later
        // network stall should still be visible even if the menu stays hidden.
        if (bufferingAfterScrub && (!external || !app.playback.loading())) bufferingAfterScrub = false;
        boolean movie = app.inMovie();
        boolean cal = app.panel == MainActivity.Panel.CALIBRATION;
        if (lastExternal != external || lastPlayingLayout != movie || lastPanel != app.panel) {
            lastExternal = external;
            lastPlayingLayout = movie;
            lastPanel = app.panel;
            requestLayout();
            invalidate();
            pad.invalidate();
        }
        if (lastPan != app.panning()) { lastPan = app.panning(); pad.invalidate(); }
        status.set(external ? Icon.GLASSES : Icon.PHONE, external ? "外屏已连接" : "手机预览");
        output.set(Icon.GLASSES,app.dual() ? "切到 2D" : "切到 3D");
        extra.set(external ? Icon.MOON : Icon.HELP, external ? "降低亮度" : "连接帮助");
        if (cal) {
            prev.set(Icon.MINUS,"减小瞳距");
            next.set(Icon.ADD,"增大瞳距");
        } else if (movie) {
            prev.set(Icon.REWIND,"后退十秒");
            next.set(Icon.FORWARD,"前进十秒");
        } else if (app.browser.home()) {
            prev.set(Icon.HISTORY,"最近播放");
            next.set(Icon.EYE,"双眼校准");
        } else {
            prev.set(Icon.UP,"上一页");
            next.set(Icon.DOWN,"下一页");
        }
        if (movie && app.panel == MainActivity.Panel.NONE)
            play.set(app.playback.playing() ? Icon.PAUSE : Icon.PLAY, app.playback.playing() ? "暂停" : "播放");
        else play.set(Icon.CHECK,cal ? "完成校准" : "确认");
        format.set(Icon.CUBE,movie ? app.projection.mode.title : "播放格式");
        local.highlight(app.browser.page.section == Browser.Section.LOCAL && !movie);
        lan.highlight(app.browser.page.section == Browser.Section.LAN && !movie);
        format.highlight(movie);
        settings.highlight(app.panel != MainActivity.Panel.NONE);
        now.invalidate();
        updateProgress();
    }

    private void slot(View v, float left, float top, float width, float height) {
        int l=px(left), t=px(top), r=px(left+width), b=px(top+height);
        bounds.put(v,new Rect(l,t,r,b));
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w,h);
        bounds.clear();
        float available = (w-safe.left-safe.right)/d;
        float width = Math.min(600,available-(available>=390 ? 42 : 32));
        float left = safe.left/d + (available-width)*.5f;
        float top = safe.top/d, bottom = (h-safe.bottom)/d;
        if (app.dimmed) {
            // Intentionally keep the handset lit at minimum brightness, not system-locked.
        } else if (expanded) {
            slot(preview,0,0,w/d,h/d);
            slot(full,w/d-56,h/d-51,45,45);
        } else {
            boolean landscape = available > bottom-top && available >= 480;
            boolean external = app.route.external();
            boolean movie = app.inMovie();
            if (landscape) {
                left = safe.left/d+16;
                width = (available-48)*.53f;
            }
            boolean compact = bottom-top < 660;
            headerX = left+3;
            headerY = top+28;
            float chipW = width < 300 ? 122 : 136;
            slot(status,left+width-chipW-46,headerY-24,chipW,48);
            slot(extra,left+width-45,headerY-24,48,48);
            top += compact ? 58 : 66;
            float navH = compact ? 68 : 96;
            float controlsH = compact ? 76 : 116;
            float nowH = movie ? (external && !compact ? 108 : 86) : external ? (compact ? 84 : 118) : 52;
            if (external) {
                float row = movie ? (nowH-86)*.55f+16 : nowH*.46f;
                slot(output,left+width-88,top+row-23,88,46);
            }
            if (landscape) {
                float right = left+width+16;
                float rw = available-width-48;
                float room = bottom-top-10;
                // Reserve playback information and scrubbing space when the preview is collapsed.
                float clipH = movie ? 86 : 0;
                if (!external) {
                    float vh = Math.max(1,Math.min(room-clipH,width/Projection.ASPECT));
                    slot(preview,left,top,width,vh);
                    slot(full,left+width-49,top+vh-47,42,42);
                    top += vh;
                }
                if (external || movie) {
                    slot(now,left,top,width,nowH);
                    if (movie) slot(seek,left,top+nowH-40,width,38);
                }
                float buttonTop=bottom-navH-controlsH;
                slot(pad,right,safe.top/d+10,rw,buttonTop-safe.top/d-12);
                buttons(right,rw,buttonTop,controlsH,navH);
            } else {
                if (!external) {
                    float fit = Math.max(90,bottom-top-navH-controlsH-nowH-105);
                    float previewH = Math.min(width/Projection.ASPECT,fit);
                    slot(preview,left,top,width,previewH);
                    top += previewH;
                    slot(full,left+width-45,top+4,44,44);
                }
                slot(now,left,top,width-(external ? 0 : 46),nowH);
                if (movie) slot(seek,left,top+nowH-40,width,38);
                top += nowH;
                float buttonTop = bottom-navH-controlsH-4;
                slot(pad,left,top,width,Math.max(1,buttonTop-top));
                buttons(left,width,buttonTop,controlsH,navH);
            }
        }
        for (int i=0;i<getChildCount();i++) {
            View child = getChildAt(i);
            Rect r = bounds.get(child);
            int visibility = r == null ? GONE : VISIBLE;
            if (child.getVisibility() != visibility) child.setVisibility(visibility);
            if (r != null) child.measure(MeasureSpec.makeMeasureSpec(Math.max(0,r.width()),MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.max(0,r.height()),MeasureSpec.EXACTLY));
        }
    }

    private void buttons(float x, float width, float top, float controls, float tabs) {
        float outer = width*.165f;
        float main = Math.min(width*.245f,96);
        float step = (width-2*outer-main)*.5f;
        slot(back,x,top,outer,controls);
        slot(prev,x+outer,top,step,controls);
        slot(play,x+outer+step,top,main,controls);
        slot(next,x+width-outer-step,top,step,controls);
        slot(center,x+width-outer,top,outer,controls);
        View[] shortcuts = {local,lan,format,settings};
        for (int i=0;i<shortcuts.length;i++) slot(shortcuts[i],x+i*width/4,top+controls,width/4,tabs);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (Map.Entry<View,Rect> e : bounds.entrySet()) {
            Rect rect = e.getValue();
            e.getKey().layout(rect.left,rect.top,rect.right,rect.bottom);
        }
    }

    private void drawHeader(Canvas c) {
        // Match the artwork crop to the handset rather than stretching it to fit the controls.
        float w=getWidth()/d;
        float h=Math.min(292,Math.max(228,w*.67f));
        float imageW=Math.max(w,h*Projection.ASPECT);
        float imageH=imageW/Projection.ASPECT;
        float x=(w-imageW)*.64f;
        float y=(h-imageH)*.48f;
        c.save();
        c.clipRect(0,0,w,h);
        c.save();
        c.translate(x,y);
        c.scale(imageW/1600,imageH/900);
        app.ocean.draw(c,app.artwork,-1,0);
        c.restore();
        art.gradient(c,0,0,w,h,0,0xad020b27,0x00020b27,true);
        art.gradient(c,0,0,w,h*.36f,0,0x8005122e,0x30041533,false);
        art.gradient(c,0,h*.36f,w,h*.64f,0,0x30041533,BG,false);
        if (app.inMovie()) c.drawColor(0x56050d21);
        c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.save();
        c.scale(d,d);
        if (app.dimmed) {
            art.middle(c,"轻触屏幕恢复触控板",getWidth()/(2*d),getHeight()/(2*d),16,0xff75878e,NORMAL);
        } else if (!expanded) {
            if (app.route.external()) drawHeader(c);
            else art.gradient(c,0,0,getWidth()/d,210,0,0xff102545,BG,false);
            float brandWidth = status.getLeft()/d - headerX - 8;
            if (brandWidth > 0) art.brand(c,getResources().getString(R.string.app_name),
                    headerX,headerY,31,brandWidth);
            if (actionGlow == null)
                actionGlow = new RadialGradient(0,0,54,0x6f00b7ff,0x0000b7ff,Shader.TileMode.CLAMP);
            c.save();
            c.translate((play.getLeft()+play.getRight())/(2*d),(play.getTop()+play.getBottom())/(2*d)+4);
            Paint glow = art.fill(WHITE);
            glow.setShader(actionGlow);
            c.drawCircle(0,0,54,glow);
            c.restore();
            Rect first = bounds.get(local),last=bounds.get(settings);
            if (first != null && last != null)
                art.line(c,first.left/d,first.top/d,last.right/d,last.top/d,LINE,.65f);
        }
        c.restore();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return app.dimmed; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!app.dimmed) return super.onTouchEvent(e);
        if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        if (app.dimmed) app.dim(false);
        return true;
    }

    private final class Now extends View {
        Now() {
            super(app);
            setContentDescription("当前播放信息");
            setOnClickListener(v -> { if (app.inMovie()) app.sheets.tracks(); else app.sheets.connection(); });
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth()/d, h=getHeight()/d;
            boolean ext = app.route.external();
            c.save();
            c.scale(d,d);
            if (app.inMovie()) {
                String name=app.playback.item.name();
                if (app.panel == MainActivity.Panel.CALIBRATION) name="模拟瞳距   "+app.projection.ipdText();
                float offset = (h-86)*.55f;
                float titleWidth = ext ? w-90 : w;
                art.write(c,name,5,offset+15,ext ? 19 : 16,WHITE,HEAVY,Paint.Align.LEFT,titleWidth-40);
                art.icon(c,Icon.MORE,titleWidth-17,offset+15,23,WHITE);
                long time = scrubbing ? seek.getProgress()*app.playback.duration()/seek.getMax() : app.shownPosition();
                String signal = (app.tracking.tracking() ? "头控  ·  " : "")+(app.dual() ? "左右双屏" : "单画面");
                float size=w<310 ? 12 : 14;
                float signalWidth = Math.min(120,w*.44f);
                art.write(c,Formats.time(time)+"  /  "+Formats.time(app.playback.duration()),
                        5,offset+40,size,0xffdbeaff,MEDIUM,Paint.Align.LEFT,w-signalWidth-14);
                art.write(c,app.playback.loading() ? "缓冲中" : signal,w-5,offset+40,size,MINT,MEDIUM,
                        Paint.Align.RIGHT,signalWidth);
            } else if (ext) {
                String title = app.panel == MainActivity.Panel.CALIBRATION ? "模拟瞳距   " + app.projection.ipdText()
                        : app.panel == MainActivity.Panel.PICTURE ? "画面设置" : app.browser.page.title;
                art.write(c,title,5,h*.30f,h>90 ? 33 : 26,WHITE,HEAVY,Paint.Align.LEFT,w-100);
                String detail = app.route.stage == null ? "" :
                        app.route.stage.getWidth()+" × "+app.route.stage.getHeight()+"    ·    ";
                art.write(c,detail + (app.dual() ? "左右双屏" : "单画面"),6,h*.66f,h>90 ? 16 : 14,
                        0xffccdbef,MEDIUM,Paint.Align.LEFT,w-100);
            } else {
                c.drawCircle(9,h/2,3.4f,art.fill(app.route.issue.isEmpty()?SKY:SAND));
                String hint = app.panel == MainActivity.Panel.CALIBRATION ? "模拟瞳距   " + app.projection.ipdText()
                        : app.route.issue.isEmpty() ? "接入眼镜后自动切换到双屏" : "外屏不可用，轻触重新检测";
                art.write(c,hint,21,h/2,13,MUTED,NORMAL,Paint.Align.LEFT,w-22);
            }
            c.restore();
        }
    }

    private final class Button extends View {
        private Icon icon;
        private String label = "";
        private final int style;
        private boolean active;

        Button(int style, Icon icon, String label) {
            super(app);
            this.style=style;
            setFocusable(true);
            set(icon,label);
        }
        void set(Icon icon, String label) {
            if (icon==this.icon && label.equals(this.label)) return;
            this.icon=icon;
            this.label=label;
            setContentDescription(label);
            invalidate();
        }
        void highlight(boolean highlighted) {
            if (highlighted!=active) { active=highlighted; invalidate(); }
        }
        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float w=getWidth()/d,h=getHeight()/d;
            boolean hot = isPressed() || isFocused();
            c.save();
            c.scale(d,d);
            int tint = hot || active ? MINT : WHITE;
            if (style == TAB) {
                if (hot || active) art.box(c,2,5,w-4,h-10,17,hot ? 0x267fe8ff : 0x137fe8ff);
                art.icon(c,icon,w/2,h*.36f,h<75 ? 23 : 26,tint);
                float size = label.length()>7 ? 10.5f : w<78 ? 12 : 14;
                art.write(c,label,w/2,h*.70f,size,
                        hot || active ? MINT : 0xffdeedff,MEDIUM,Paint.Align.CENTER,w-5);
            } else if (style == OUTPUT) {
                art.box(c,2,6,w-4,h-12,17,hot ? MINT : 0xe3072d4b);
                art.edge(c,2,6,w-4,h-12,17,0x9983e7ff,1);
                art.middle(c,label,w/2,h/2,14,hot ? INK : MINT,HEAVY);
            } else if (style == STATUS) {
                boolean connected = app.route.external();
                int color = connected ? 0xff94f0ff : WHITE;
                art.box(c,2,6,w-4,h-12,18,hot ? 0xff194870 : 0xbb001733);
                art.edge(c,2,6,w-4,h-12,18,hot ? MINT : 0x59a0e3ff,1);
                if (connected) c.drawCircle(18,h/2,3.5f,art.fill(color));
                else art.icon(c,icon,20,h/2,18,SKY);
                art.middle(c,label,w/2+(connected ? -1 : 4),h/2,w<130 ? 13 : 14,color,HEAVY);
                art.icon(c,Icon.DOWN,w-18,h/2,15,color);
            } else if (style == PRIMARY) {
                float r=Math.min(36.5f,Math.min(w*.46f,h*.41f));
                if (hot) c.drawCircle(w/2,h/2,r,art.fill(WHITE));
                else art.gradient(c,w/2-r,h/2-r,2*r,2*r,r,0xffbbf9ff,0xff64dbff,false);
                art.icon(c,icon,w/2,h/2,Math.min(32,r*1.08f),INK);
            } else {
                boolean small = this == extra || this == full;
                float radius=small ? 20 : Math.min(26.5f,w*.45f);
                if (hot || !small || (this == full && expanded))
                    c.drawCircle(w/2,h/2,radius,art.fill(hot || small ? 0xdc193458 : 0x0ea9ccff));
                art.icon(c,icon,w/2,h/2,small ? 24 : 26,tint);
            }
            c.restore();
        }
    }
}
