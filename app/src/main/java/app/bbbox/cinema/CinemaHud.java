package app.bbbox.cinema;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.format.DateFormat;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static app.bbbox.cinema.Art.*;
import static app.bbbox.cinema.StereoDepth.*;
import static app.bbbox.cinema.Browser.Section;
import static app.bbbox.cinema.MainActivity.Panel;

/** 1600 × 900 design space per eye. Painting and hit testing share exactly the same rectangles. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed explicitly with a controller, never inflated from XML.
final class CinemaHud extends View {
    private record Target(RectF bounds, float relief, Runnable action) {}
    private float relief, translation;
    private final Art a = new Art();
    private final MainActivity app;
    private final Projection p;
    private final boolean external;
    private final List<Target> targets = new ArrayList<>();
    private boolean firstEye;
    private boolean dual;
    private float x, y;
    private int eye;
    private String clock = "";
    private long clockMinute = -1;
    private String homeLocal = "", homeShared = "", homeHistory = "";
    private float startX, startY, lastX, lastY;
    private boolean drag, draggingProgress, movingPanorama;
    private final float slop;

    CinemaHud(Context context, MainActivity app, boolean external) {
        super(context);
        this.app = app;
        this.external = external;
        p = app.projection;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setContentDescription(context.getString(R.string.app_name) + " 预览");
        setClickable(true);
    }

    private boolean hit(float left, float top, float width, float height, Runnable run) {
        if (firstEye && run != null) targets.add(new Target(new RectF(left,top,left+width,top+height),relief,run));
        return run != null && x >= left && x < left + width && y >= top && y < top + height;
    }

    // Keep targets in one shared space. Only direct preview touches need the inverse transform.
    private float shift(int side, float depth) {
        return dual && app.panel != Panel.CALIBRATION ? offset(side, p.shift(), depth) : 0;
    }

    private void layer(Canvas c, float depth) {
        float next = shift(eye, depth);
        c.translate(next - translation, 0);
        translation = next;
        relief = depth;
    }

    private float unproject(float screenX, float screenY, int side) {
        if (!dual || app.panel == Panel.CALIBRATION) return screenX;
        for (int i = targets.size() - 1; i >= 0; i--) {
            Target target = targets.get(i);
            float logical = screenX - shift(side, target.relief());
            if (target.bounds().contains(logical, screenY)) return logical;
        }
        return screenX - shift(side, app.panel == Panel.PICTURE ? StereoDepth.PANEL : MENU);
    }

    void activate() {
        if (app.inMovie() && app.panel == Panel.NONE && !app.controls) {
            app.showControls();
            return;
        }
        for (int i = targets.size()-1; i >= 0; i--) {
            Target t = targets.get(i);
            if (t.bounds().contains(app.cursorX, app.cursorY)) {
                t.action().run();
                app.refresh();
                return;
            }
        }
        if (app.panel != Panel.NONE) {
            if (app.panel == Panel.PICTURE && (app.cursorX < 257 || app.cursorX > 1343)) app.back();
        } else if (app.inMovie()) app.toggleControls();
    }

    @Override public boolean performClick() {
        super.performClick();
        activate();
        return true;
    }

    /** Touching the small preview directly is optional. Relative touchpad input uses activate(). */
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (getWidth() < 1 || getHeight() < 1) return false;
        float screenWidth = getWidth() / (dual ? 2f : 1f);
        int side = dual && e.getX() >= screenWidth ? 1 : 0;
        float py = e.getY() * 900 / getHeight();
        float px = unproject((e.getX() / screenWidth - side) * 1600, py, side);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                startX = lastX = e.getX();
                startY = lastY = e.getY();
                drag = false;
                draggingProgress = app.inMovie() && app.controls && app.panel == Panel.NONE && py >= 645 && py <= 728;
                movingPanorama = app.panning();
                app.point(px, py);
                return true;
            }
            case MotionEvent.ACTION_MOVE -> {
                if (Math.hypot(e.getX()-startX,e.getY()-startY) > slop) drag = true;
                if (movingPanorama && drag) {
                    p.pan((lastX-e.getX()) * p.fov / screenWidth, (e.getY()-lastY)*p.fov/screenWidth);
                    app.refresh();
                } else if (!app.inMovie() && !app.browser.home() && app.panel == Panel.NONE && drag) {
                    app.browser.scroll((lastY-e.getY()) * 420 / getHeight());
                } else app.point(px,py);
                lastX = e.getX();
                lastY = e.getY();
            }
            case MotionEvent.ACTION_UP -> {
                app.point(px,py);
                if (draggingProgress && drag) seekAtCursor();
                else if (!drag) performClick();
            }
            case MotionEvent.ACTION_CANCEL -> { drag = false; draggingProgress = false; }
            default -> { }
        }
        return true;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        targets.clear();
        dual = app.dual();
        int count = dual ? 2 : 1;
        x = app.cursorX;
        y = app.cursorY;
        long minute = System.currentTimeMillis() / 60000;
        if (minute != clockMinute) {
            clockMinute = minute;
            clock = DateFormat.format("HH:mm", new Date()).toString();
        }
        if (!app.inMovie() && app.browser.home()) {
            int local = app.library.sources(false).size(), network = app.library.sources(true).size();
            int history = app.library.history.size();
            homeLocal = local == 0 ? "选择文件或文件夹" : local + " 个文件夹";
            homeShared = network == 0 ? "发现电脑或 NAS" : network + " 个 SMB 共享";
            homeHistory = history == 0 ? "暂无播放记录" : history + " 条播放记录";
        }
        for (eye=0; eye<count; eye++) {
            firstEye = eye == 0;
            c.save();
            float w = getWidth() / (float)count;
            c.translate(eye*w,0);
            c.clipRect(0,0,w,getHeight());
            c.scale(w/1600f, getHeight()/900f);
            translation = relief = 0;
            if (app.panel == Panel.CALIBRATION) {
                calibration(c);
            } else {
                if (app.inMovie()) {
                    layer(c, CAPTION);
                    movie(c);
                }
                else {
                    backdrop(c);
                    if (app.panel == Panel.NONE) {
                        layer(c, MENU);
                        if (app.browser.home()) home(c);
                        else files(c);
                    }
                }
                if (app.panel == Panel.PICTURE) {
                    layer(c, StereoDepth.PANEL);
                    picture(c);
                }
            }
            if (!app.message.isEmpty() && app.panel == Panel.NONE) {
                layer(c, NOTICE);
                float top = app.inMovie() ? 146 : 620;
                a.box(c,354,top,892,63,31,0xf00b1e40);
                a.edge(c,354,top,892,63,31,LINE,1.5f);
                a.write(c,app.message,800,top+31,26,WHITE,MEDIUM,Paint.Align.CENTER,840);
            }
            if ((app.panel != Panel.NONE || !app.inMovie() || app.controls)
                    && (external || app.remote.pointerVisible())) cursor(c);
            c.restore();
        }
    }

    private void cursor(Canvas c) {
        float depth = app.panel == Panel.PICTURE ? StereoDepth.PANEL : MENU;
        for (int i=targets.size()-1; i>=0; i--) {
            Target t = targets.get(i);
            if (t.bounds().contains(x,y)) { depth = t.relief(); break; }
        }
        layer(c, depth + 1);
        float safe = 20 + Math.abs(translation);
        float cx = Projection.clamp(x, safe, 1600 - safe);
        c.drawCircle(cx,y,20,a.fill(0x4404112e));
        c.drawCircle(cx,y,15,a.stroke(0xdd071734,6));
        c.drawCircle(cx,y,15,a.stroke(WHITE,3.6f));
        c.drawCircle(cx,y,6,a.fill(MINT));
    }

    private void backdrop(Canvas c) {
        if (app.browser.home()) {
            a.gradient(c,0,0,1600,214,0,0xa6020c26,0x00020c26,false);
            a.gradient(c,0,0,1100,900,0,0x4d000419,0x00000419,true);
            a.gradient(c,0,598,1600,302,0,0x00000512,0x99000512,false);
        } else c.drawColor(0xd1050d21);
    }

    private void pill(Canvas c, float left, float top, float width, float height, String text,
                      Icon icon, boolean primary, Runnable click) {
        boolean hover = hit(left,top,width,height,click);
        int fg = primary || hover ? INK : WHITE;
        int bg = primary ? (hover ? WHITE : MINT) : (hover ? MINT : GLASS);
        a.box(c,left,top,width,height,height/2,bg);
        if (!primary && !hover) a.edge(c,left,top,width,height,height/2,0x55cbdee8,1.6f);
        if (icon != null) a.icon(c,icon,left+height*.56f,top+height*.5f,height*.45f,fg);
        a.middle(c,text,left+width/2+(icon == null ? 0 : height*.27f),top+height/2,
                Math.min(30,height*.415f),fg,MEDIUM);
    }

    private void round(Canvas c, float cx, float cy, float r, Icon icon, Runnable click) {
        boolean hover = hit(cx-r,cy-r,2*r,2*r,click);
        c.drawCircle(cx,cy,r,a.fill(hover ? MINT : GLASS));
        if (!hover) c.drawCircle(cx,cy,r,a.stroke(LINE,1.6f));
        a.icon(c,icon,cx,cy,r*1.06f,hover ? INK : WHITE);
    }

    private void home(Canvas c) {
        layer(c, STATUS);
        a.brand(c,getResources().getString(R.string.app_name),87,87,50,0);
        a.box(c,1152,53,358,69,35,0x92071b3e);
        a.edge(c,1152,53,358,69,35,0x60d9f4ff,1.5f);
        a.icon(c,Icon.GLASSES,1195,87,34,0xffa4f3ff);
        a.middle(c,dual ? "左右双屏" : "单画面",1272,87,24,WHITE,MEDIUM);
        a.line(c,1340,75,1340,99,0x66eafaff,1.5f);
        a.middle(c,clock,1397,87,27,WHITE,HEAVY);
        boolean settings = hit(1443,53,67,69,app::picture);
        c.drawCircle(1476,87,26,a.fill(settings ? MINT : 0x31daeeff));
        a.icon(c,Icon.SLIDERS,1476,87,29,settings ? INK : WHITE);

        layer(c, TITLE);
        Library.Recent last = app.library.homeRecent();
        for (int i=0; i<6; i++) {
            float h = switch (i) { case 1,3 -> 7; case 2 -> 11; default -> 3.3f; };
            a.line(c,102+i*4.7f,232-h,102+i*4.7f,232+h,MINT,2.4f);
        }
        a.label(c,last == null ? "开始观影" : "上次观看",143,232,24,0xff99ecff,MEDIUM);
        String title = last == null ? Section.HOME.title : Formats.title(last.item().name());
        float size = Projection.clamp(98 * 517 / Math.max(1,a.width(title,98,HEAVY)),52,98);
        a.write(c,title,99,329,size,WHITE,HEAVY,Paint.Align.LEFT,527);
        if (last == null) {
            a.label(c,"从本地或局域网选择视频",102,431,29,0xffdcecff,MEDIUM);
        } else {
            float next = badge(c,101,Formats.badge(last.videoWidth(),last.item().name()));
            next = badge(c,next,last.mode().title);
            String time = Formats.time(last.position());
            if (last.duration() > 0) time += "  /  " + Formats.time(last.duration());
            a.write(c,time,next+7,432,25,0xffdfefff,MEDIUM,Paint.Align.LEFT,630-next);
            if (last.duration() > 0) {
                a.box(c,101,474,460,6,3,0x55ceddff);
                float played = 460 * Projection.clamp((float)last.position()/last.duration(),0,1);
                if (played > 0) a.box(c,101,474,played,6,3,MINT);
            }
        }
        layer(c, BUTTON);
        homeButton(c,101,last == null ? "打开视频" : "继续播放",Icon.PLAY,
                last == null ? () -> app.pick(false) : () -> app.open(last.item()));
        homeButton(c,355,dual ? "切到 2D" : "切到 3D",Icon.GLASSES,app::toggleOutput);

        layer(c, MENU);
        source(c,94,Icon.FOLDER,homeLocal,SKY,Section.LOCAL);
        source(c,500,Icon.SERVER,homeShared,0xff80edfa,Section.LAN);
        source(c,906,Icon.HISTORY,homeHistory,0xffc7b1ff,Section.HISTORY);
        boolean hover = hit(1312,701,194,137,app::calibrate);
        glass(c,1312,194,hover);
        a.icon(c,Icon.TARGET,1409,746,39,hover ? MINT : 0xffd1e3fa);
        a.middle(c,"双眼校准",1409,796,23,WHITE,MEDIUM);
    }

    private float badge(Canvas c, float left, String text) {
        float width = Math.min(166, a.width(text,21,MEDIUM)+21);
        a.box(c,left,414,width,36,7,0x18b8d7ff);
        a.edge(c,left,414,width,36,7,0x87c4e6ff,1.5f);
        a.write(c,text,left+width/2,432,21,0xffdfefff,MEDIUM,Paint.Align.CENTER,width-16);
        return left+width+13;
    }

    private void homeButton(Canvas c, float left, String text, Icon icon, Runnable click) {
        boolean hover = hit(left,520,235,80,click);
        boolean primary = icon == Icon.PLAY;
        int fg = primary || hover ? INK : WHITE;
        a.box(c,left,520,235,80,40,hover ? MINT : primary ? 0xfff5fdff : 0x60345080);
        if (!primary || hover) a.edge(c,left,520,235,80,40,hover ? WHITE : 0x80b3deff,hover ? 3 : 1.6f);
        a.icon(c,icon,left+55,560,32,fg);
        a.middle(c,text,left+140,560,28,fg,HEAVY);
    }

    private void glass(Canvas c, float left, float width, boolean hover) {
        a.gradient(c,left,701,width,137,27,hover ? 0xef244c75 : 0xb11d3256,
                hover ? 0xe9163254 : 0xad0c1c3a,true);
        a.edge(c,left,701,width,137,27,hover ? MINT : 0x54c6e8ff,hover ? 3.5f : 1.5f);
    }

    private void source(Canvas c, float left, Icon icon, String description, int tint, Section section) {
        boolean hover = hit(left,701,389,137,() -> app.visit(section));
        glass(c,left,389,hover);
        a.gradient(c,left+28,733,72,72,21,0x30000000 | (tint & 0xffffff),0x10000000 | (tint & 0xffffff),false);
        a.icon(c,icon,left+64,769,43,tint);
        a.label(c,section.title,left+122,750,30,WHITE,HEAVY);
        a.write(c,description,left+122,794,21,MUTED,NORMAL,Paint.Align.LEFT,213);
        a.icon(c,Icon.NEXT,left+349,769,25,hover ? MINT : MUTED);
    }

    private void files(Canvas c) {
        Browser b = app.browser;
        Browser.Page page = b.page;
        round(c,126,99,38,Icon.BACK,app::back);
        a.write(c,page.trail(),196,66,23,MUTED,MEDIUM,Paint.Align.LEFT,940);
        a.write(c,page.title,194,123,49,WHITE,HEAVY,Paint.Align.LEFT,976);
        if (page.section == Section.HISTORY && !page.rows.isEmpty())
            pill(c,1140,65,186,66,"清空记录",Icon.DELETE,false,app.sheets::clearHistory);
        else if (page.section == Section.FOLDER) round(c,1353,99,36,Icon.REFRESH,b::reload);
        round(c,1468,99,36,Icon.HOME,() -> app.visit(Section.HOME));
        a.box(c,90,194,1420,548,32,0xd00a1935);
        a.edge(c,90,194,1420,548,32,LINE,1.5f);
        int total = page.rows.size();
        if (page.loading || total == 0) {
            boolean error = !page.error.isEmpty();
            a.icon(c,page.loading ? Icon.REFRESH : (error ? Icon.HELP : Icon.FOLDER),800,380,67,error ? SAND : MINT);
            String status = page.loading ? "正在读取…" : error ? page.error :
                    page.section == Section.HISTORY ? "还没有播放记录" : "这个文件夹中没有可显示的视频";
            a.write(c,status,800,479,33,WHITE,MEDIUM,Paint.Align.CENTER,1200);
            if (error) pill(c,704,550,192,68,"重试",Icon.REFRESH,true,b::reload);
        } else {
            for (int i=0; i<Browser.PAGE_SIZE && i+page.offset<total; i++) {
                Browser.Row row = page.rows.get(i+page.offset);
                float top = 204+i*88;
                boolean hasRemove = row.remove() != null;
                boolean hover = hit(101,top,hasRemove ? 1290 : 1398,87,row.open());
                if (hover) {
                    a.box(c,102,top,hasRemove ? 1289 : 1396,86,18,0x294cc9ff);
                    a.edge(c,102,top,hasRemove ? 1289 : 1396,86,18,0xbb7fe8ff,1.7f);
                } else if (i > 0) a.line(c,142,top,1458,top,0x1fc1deec,1.2f);
                int tint = row.icon() == Icon.VIDEO ? SKY : MINT;
                a.icon(c,row.icon(),160,top+43,36,tint);
                a.write(c,row.title(),209,top+43,31,WHITE,MEDIUM,Paint.Align.LEFT,hasRemove ? 635 : 742);
                a.write(c,row.detail(),hasRemove ? 1325 : 1412,top+43,24,MUTED,NORMAL,Paint.Align.RIGHT,420);
                if (hasRemove) {
                    boolean del = hit(1398,top,88,87,row.remove());
                    a.icon(c,Icon.DELETE,1442,top+43,31,del ? SAND : MUTED);
                } else a.icon(c,Icon.NEXT,1455,top+43,23,hover ? MINT : FAINT);
            }
        }
        a.label(c,total == 0 ? "0 项" : (page.offset+1) + " – " + Math.min(page.offset+Browser.PAGE_SIZE,total)
                + "   /   " + total + " 项",108,810,26,MUTED,MEDIUM);
        if (total > Browser.PAGE_SIZE) {
            if (page.offset > 0) round(c,1347,810,33,Icon.UP,() -> b.byPage(-1));
            if (page.offset+Browser.PAGE_SIZE < total) round(c,1460,810,33,Icon.DOWN,() -> b.byPage(1));
            a.right(c,"双指滚动列表",1260,810,24,MUTED,NORMAL);
        } else a.right(c,"长按触控板返回",1494,810,24,MUTED,NORMAL);
    }

    private void movie(Canvas c) {
        Playback v = app.playback;
        if (!v.subtitle.isEmpty() && app.panel == Panel.NONE) {
            String[] lines = v.subtitle.split("\n");
            float baseline = (app.controls ? 589 : 791) - 49 * (Math.min(lines.length,3)-1);
            for (int i=0; i<lines.length && i<3; i++) {
                for (int d=0; d<4; d++) {
                    a.write(c,lines[i],800+(d==0 ? -2 : d==1 ? 2 : 0),baseline+(d==2 ? -2 : d==3 ? 2 : 0),
                            40,0xe8000000,MEDIUM,Paint.Align.CENTER,1370);
                }
                a.write(c,lines[i],800,baseline,40,WHITE,MEDIUM,Paint.Align.CENTER,1370);
                baseline += 49;
            }
        }
        if (app.panel != Panel.NONE) return;
        layer(c, MENU);
        boolean quietSeek = v.skipping() || (external && app.remote.seekingOnPhone());
        if (v.loading() && (app.controls || !quietSeek)) {
            a.box(c,666,409,268,82,41,0xdb061736);
            a.middle(c,"正在缓冲…",800,450,30,MINT,MEDIUM);
        } else if (!v.error.isEmpty()) {
            c.drawColor(0xae02060b);
            a.icon(c,Icon.HELP,800,320,60,SAND);
            a.write(c,v.error,800,407,32,WHITE,MEDIUM,Paint.Align.CENTER,1270);
            pill(c,573,481,204,69,"返回",Icon.BACK,false,app::exitMovie);
            pill(c,814,481,204,69,"重试",Icon.REFRESH,true,app::togglePlay);
        }
        if (!app.controls) return;
        a.gradient(c,-64,0,1728,208,0,0xe0020a1c,0,false);
        a.gradient(c,-64,533,1728,367,0,0,0xf502091c,false);
        round(c,105,88,37,Icon.BACK,app::exitMovie);
        a.write(c,v.item.name(),168,86,35,WHITE,HEAVY,Paint.Align.LEFT,920);
        String info = (v.videoWidth == 0 ? "" : v.videoWidth+" × "+v.videoHeight+"    ·    ") +
                (dual ? "左右双屏" : "单画面");
        a.right(c,info,1502,88,25,WHITE,MEDIUM);
        long duration = v.duration(), position = app.shownPosition();
        a.label(c,Formats.time(position),100,647,25,WHITE,MEDIUM);
        a.right(c,Formats.time(duration),1500,647,25,WHITE,MEDIUM);
        boolean hover = hit(94,657,1412,65,this::seekAtCursor);
        a.box(c,100,683,1400,8,4,0x55ffffff);
        if (duration > 0) {
            a.box(c,100,683,1400f*v.buffered()/duration,8,4,0x60ffffff);
            float played = 1400f*position/duration;
            a.box(c,100,683,played,8,4,MINT);
            c.drawCircle(100+played,687,hover ? 14 : 9,a.fill(MINT));
            if (hover) {
                long selected = (long)(duration * Projection.clamp((x-100)/1400,0,1));
                a.middle(c,Formats.time(selected),Projection.clamp(x,269,1331),646,26,MINT,MEDIUM);
            }
        }
        layer(c, BUTTON);
        round(c,133,786,39,Icon.REWIND,() -> app.skip(-10));
        boolean play = hit(185,738,96,96,app::togglePlay);
        c.drawCircle(233,786,47,a.fill(play ? WHITE : MINT));
        a.icon(c,v.playing()?Icon.PAUSE:Icon.PLAY,233,786,42,INK);
        round(c,333,786,39,Icon.FORWARD,() -> app.skip(10));
        int i=0;
        for (Projection.Mode m : Projection.Mode.values()) {
            float w = m == Projection.Mode.FLAT ? 105 : m == Projection.Mode.SBS ? 160 : 226;
            float left = switch(i++) {case 0 -> 430; case 1 -> 550; case 2 -> 725; default -> 966;};
            pill(c,left,752,w,68,m.title,null,p.mode == m,() -> app.setMode(m));
        }
        if (p.mode.spherical()) round(c,1271,786,36,Icon.TARGET,app::recenter);
        round(c,1370,786,36,Icon.MUSIC,app.sheets::tracks);
        round(c,1472,786,36,Icon.SLIDERS,app::picture);
    }

    private void seekAtCursor() {
        app.playback.seek((long)(app.playback.duration()*Projection.clamp((app.cursorX-100)/1400,0,1)));
        app.showControls();
    }

    private void option(Canvas c, float left, float cy, float width, String title, boolean on, Runnable run) {
        boolean hover = hit(left,cy-31,width,62,run);
        a.box(c,left,cy-31,width,62,15,on ? 0xff143f64 : 0xff172e4f);
        a.edge(c,left,cy-31,width,62,15,hover ? WHITE : on ? MINT : LINE,hover ? 3 : 1.5f);
        a.middle(c,title,left+width/2,cy,26,on ? MINT : WHITE,MEDIUM);
    }

    private void picture(Canvas c) {
        c.drawColor(0x7202081b);
        a.box(c,252,62,1096,776,34,0xf50d1c39);
        a.edge(c,252,62,1096,776,34,LINE,1.8f);
        a.label(c,"画面设置",316,134,42,WHITE,HEAVY);
        a.right(c,dual ? "双屏输出，请开启眼镜 3D" : "当前输出为单画面",1192,134,24,MUTED,NORMAL);
        round(c,1275,134,32,Icon.CLOSE,app::back);
        a.line(c,310,190,1290,190,LINE,1.4f);
        a.label(c,"视频格式",317,252,28,MUTED,MEDIUM);
        for (int i=0;i<4;i++) {
            Projection.Mode m = Projection.Mode.values()[i];
            option(c,530+i*191,252,178,m.shortTitle,p.mode==m,() -> app.setMode(m));
        }
        a.label(c,"眼镜输出",317,340,28,MUTED,MEDIUM);
        for (int i=0;i<3;i++) {
            Projection.Output o = Projection.Output.values()[i];
            option(c,530+i*255,340,242,o.title,p.output==o,() -> app.setOutput(o));
        }
        a.label(c,"左右片源比例",317,428,28,MUTED,MEDIUM);
        for (int i=0;i<3;i++) {
            Projection.Packing packing = Projection.Packing.values()[i];
            option(c,530+i*255,428,242,packing.title,p.packing==packing,() -> {p.packing=packing; app.pictureChanged();});
        }
        a.label(c,p.mode.spherical() ? "水平视场角" : "画面缩放",317,520,28,MUTED,MEDIUM);
        round(c,566,520,31,Icon.MINUS,() -> adjustScale(-1));
        a.middle(c,p.scaleText(),709,520,30,WHITE,MEDIUM);
        round(c,855,520,31,Icon.ADD,() -> adjustScale(1));
        option(c,941,520,341,p.swap ? "左右眼已交换" : "交换左右眼",p.swap,() -> {p.swap=!p.swap; app.pictureChanged();});
        a.label(c,"模拟瞳距",317,614,28,MUTED,MEDIUM);
        round(c,566,614,31,Icon.MINUS,() -> adjustIpd(-.5f));
        a.middle(c,p.ipdText(),709,614,30,MINT,MEDIUM);
        round(c,855,614,31,Icon.ADD,() -> adjustIpd(.5f));
        option(c,941,614,341,"双眼校准",false,app::calibrate);
        a.line(c,310,674,1290,674,LINE,1.4f);
        pill(c,314,720,218,65,"恢复默认",Icon.REFRESH,false,app::resetPicture);
        boolean show = app.library.showContinueOnHome();
        option(c,598,752,404,show ? "首页继续播放  ·  已开启" : "首页继续播放  ·  已关闭",
                show,() -> app.setShowContinueOnHome(!show));
        pill(c,1068,720,216,65,"完成",Icon.CHECK,true,app::back);
    }

    private void adjustIpd(float delta) {
        p.setIpd(p.ipd+delta);
        app.pictureChanged();
    }

    private void adjustScale(int dir) {
        p.setScale(p.scale()+dir*(p.mode.spherical() ? 3f : .05f));
        app.pictureChanged();
    }

    private void calibration(Canvas c) {
        c.drawColor(0xff040b19);
        c.save();
        c.translate((firstEye ? -1 : 1)*p.shift()*1600,0);
        for (int i=-8; i<=8; i++) a.line(c,800+i*100,146,800+i*100,646,0x254abdff,1);
        for (int i=-2; i<=2; i++) a.line(c,103,396+i*100,1497,396+i*100,0x254abdff,1);
        for (int r: new int[]{55,124,196}) c.drawCircle(800,396,r,a.stroke(r==124 ? MINT : 0x99bdeadc,3));
        a.line(c,497,396,1103,396,WHITE,2.5f);
        a.line(c,800,171,800,621,WHITE,2.5f);
        c.drawCircle(800,396,10,a.fill(MINT));
        // Complementary markers merge into one cross. L and R remain legible with one eye closed.
        if (firstEye) {
            a.line(c,800,320,800,472,MINT,7);
            a.middle(c,"L",349,395,73,MINT,HEAVY);
        } else {
            a.line(c,724,396,876,396,MINT,7);
            a.middle(c,"R",1251,395,73,SAND,HEAVY);
        }
        c.restore();
        a.middle(c,"双眼校准",800,78,42,WHITE,HEAVY);
        a.middle(c,"将眼镜切到 3D 模式，调至两侧圆环重合",800,663,26,MUTED,NORMAL);
        round(c,552,760,38,Icon.MINUS,() -> adjustIpd(-.5f));
        a.middle(c,"模拟瞳距   " + p.ipdText(),800,760,34,WHITE,MEDIUM);
        round(c,1048,760,38,Icon.ADD,() -> adjustIpd(.5f));
        pill(c,1250,726,206,68,"完成",Icon.CHECK,true,app::back);
        pill(c,142,726,206,68,"复位",Icon.REFRESH,false,() -> {p.setIpd(64);app.pictureChanged();});
        a.middle(c,"仅调整图像水平间距，不改变镜片间距",800,846,22,FAINT,NORMAL);
    }
}
