package app.bbbox.cinema;

import android.app.Presentation;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/** Owns exactly one cinema at a time. Disconnects return a paused image to the handset. */
final class DisplayRoute implements DisplayManager.DisplayListener {
    private final MainActivity app;
    private final DisplayManager manager;
    private EyeWindow window;
    private boolean started;
    private long reconnectUntil;
    private final Runnable reroute = () -> route(false);
    private int selected = -1;
    CinemaStage stage;
    String issue = "";

    DisplayRoute(MainActivity app) {
        this.app = app;
        manager = (DisplayManager)app.getSystemService(Context.DISPLAY_SERVICE);
    }

    void start() {
        if (started) return;
        started = true;
        manager.registerDisplayListener(this, app.main);
        route(false);
    }

    void stop() {
        started = false;
        manager.unregisterDisplayListener(this);
        app.main.removeCallbacks(reroute);
        reconnectUntil = 0;
        if (external()) app.projection.disconnected();
        remove();
    }

    void select(int id) {
        selected = id;
        route(true);
    }

    List<Display> displays() {
        List<Display> list = new ArrayList<>();
        int phone = app.getWindowManager().getDefaultDisplay().getDisplayId();
        for (Display d : manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            if (d.isValid() && d.getDisplayId() != phone && d.getDisplayId() != Display.DEFAULT_DISPLAY
                    && (d.getFlags() & Display.FLAG_PRIVATE) == 0) list.add(d);
        }
        return list;
    }

    private Display choose() {
        if (selected == Display.DEFAULT_DISPLAY) return null;
        List<Display> list = displays();
        if (list.isEmpty()) return null;
        for (Display d : list) if (d.getDisplayId() == selected) return d;
        // Keep the OS preferred display unless there is an explicitly identifiable pair of glasses.
        for (Display d : list) {
            String label = d.getName().toLowerCase(java.util.Locale.ROOT);
            if (label.contains("rayneo") || label.contains("雷鸟") || label.contains("nxtwear")) return d;
        }
        return list.get(0);
    }

    boolean external() { return window != null; }
    int selection() { return selected; }
    Display active() { return window == null ? null : window.getDisplay(); }

    private void remove() {
        EyeWindow old = window;
        window = null;
        if (stage != null) stage.dispose();
        stage = null;
        if (old != null) {
            old.setOnDismissListener(null);
            if (old.isShowing()) old.dismiss();
        }
        app.remote.preview(null);
    }

    void route(boolean force) {
        if (!started || app.isFinishing() || app.isDestroyed()) return;
        Display target = choose();
        if (!force && stage != null && ((target == null && window == null) ||
                (window != null && window.isShowing() && target != null &&
                        window.getDisplay().getDisplayId() == target.getDisplayId()))) {
            if (target != null) observe(target);
            stage.requestLayout();
            app.refresh();
            return;
        }
        boolean wasExternal = external();
        if (wasExternal && target == null) app.tracking.stop();
        if (wasExternal && target == null && app.playback.playing()) {
            reconnectUntil = SystemClock.uptimeMillis() + 6000;
            app.playback.pause();
        }
        remove();
        issue = "";
        if (target != null) {
            EyeWindow candidate = new EyeWindow(target);
            try {
                candidate.setOnDismissListener(dialog -> {
                    if (window == candidate && started) {
                        app.main.removeCallbacks(reroute);
                        app.main.postDelayed(reroute, 180);
                    }
                });
                candidate.show();
                window = candidate;
                stage = candidate.content;
                observe(target);
                app.remote.preview(null);
                if (reconnectUntil > SystemClock.uptimeMillis()) app.playback.play();
                reconnectUntil = 0;
            } catch (WindowManager.InvalidDisplayException | WindowManager.BadTokenException | SecurityException e) {
                if (candidate.content != null) candidate.content.dispose();
                if (candidate.isShowing()) candidate.dismiss();
                issue = "系统未开放外屏窗口，请退出 DeX 后重新检测。";
            }
        }
        if (stage == null) {
            if (wasExternal) app.projection.disconnected();
            stage = new CinemaStage(app, app, false);
            app.remote.preview(stage);
            if (wasExternal && app.inMovie()) app.notifyUser("外屏已断开，已暂停");
        }
        app.refresh();
    }

    private void observe(Display display) {
        Display.Mode mode = display.getMode();
        if (app.projection.externalSignal(mode.getPhysicalWidth(), mode.getPhysicalHeight()))
            app.onReturnTo2D();
    }

    void userPlaybackChange() { reconnectUntil = 0; }

    private void schedule(long delay) {
        app.main.removeCallbacks(reroute);
        if (started) app.main.postDelayed(reroute, delay);
    }

    @Override public void onDisplayAdded(int displayId) { schedule(200); }
    @Override public void onDisplayRemoved(int displayId) {
        if (selected == displayId) selected = -1;
        schedule(30);
    }
    @Override public void onDisplayChanged(int displayId) {
        if (displayId != Display.DEFAULT_DISPLAY) schedule(160);
    }

    static void immersive(Window w, boolean hide) {
        if (w == null) return;
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = w.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                if (hide) controller.hide(WindowInsets.Type.systemBars());
                else controller.show(WindowInsets.Type.systemBars());
            }
        } else {
            w.getDecorView().setSystemUiVisibility(hide
                    ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    : View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private final class EyeWindow extends Presentation {
        CinemaStage content;

        EyeWindow(Display display) {
            super(app, display, R.style.Theme_Cinema_Screen);
            setCancelable(false);
        }

        @Override protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            content = new CinemaStage(getContext(), app, true);
            setContentView(content);
            Window w = getWindow();
            if (w != null) {
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
                w.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
                immersive(w, true);
            }
        }

        @Override public void onDisplayChanged() {
            super.onDisplayChanged();
            if (content != null) content.requestLayout();
        }
    }
}
