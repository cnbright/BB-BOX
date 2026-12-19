package app.bbbox.cinema;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.window.OnBackInvokedDispatcher;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements Playback.Host {
    enum Panel { NONE, PICTURE, CALIBRATION }
    private static final int PICK_FILE = 101, PICK_TREE = 102;
    final Handler main = new Handler(Looper.getMainLooper());
    final ExecutorService workers = Executors.newFixedThreadPool(3);
    final Projection projection = new Projection();
    Library library;
    Playback playback;
    Browser browser;
    SmbDiscovery discovery;
    DisplayRoute route;
    GtTracking tracking;
    Remote remote;
    Sheets sheets;
    final OceanScene ocean = new OceanScene();
    Bitmap artwork;
    Abyss stereoArt;
    Panel panel = Panel.NONE;
    private Panel beforeCalibration = Panel.NONE;
    private Projection.Mode nextMode;
    boolean controls = true, dimmed;
    float cursorX = 800, cursorY = 450;
    String message = "";
    private long hideAt, messageUntil, nextSave, nextClock;
    private boolean active;
    private boolean immersive;
    private int pickerGeneration;
    private long touchSeek = -1;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        library = new Library(this);
        library.loadOptions(projection);
        artwork = BitmapFactory.decodeResource(getResources(), R.drawable.abyss);
        workers.execute(() -> {
            Abyss pair = Abyss.render(getResources(), artwork);
            if (pair != null) deliver(() -> {
                stereoArt = pair;
                if (route.stage != null && !inMovie()) route.stage.ocean.invalidate();
            });
        });
        browser = new Browser(this, library);
        discovery = new SmbDiscovery(this);
        sheets = new Sheets(this);
        playback = new Playback(this, this, projection, library);
        route = new DisplayRoute(this);
        tracking = new GtTracking(this);
        remote = new Remote(this);
        setContentView(remote);
        DisplayRoute.immersive(getWindow(), false);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::systemBack);
    }

    @Override protected void onStart() {
        super.onStart();
        active = true;
        route.start();
        updateDiscovery();
        main.post(tick);
    }

    @Override protected void onResume() {
        super.onResume();
        route.route(false);
        refresh();
    }

    @Override protected void onStop() {
        active = false;
        discovery.setVisible(false);
        touchSeek = -1;
        main.removeCallbacks(tick);
        tracking.stop();
        playback.pause();
        playback.save();
        library.saveOptions(projection);
        route.stop();
        if (dimmed) dim(false);
        super.onStop();
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        sheets.dismiss();
        tracking.destroy();
        workers.shutdownNow();
        playback.release();
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        remote.adapt();
        refresh();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) DisplayRoute.immersive(getWindow(), immersive);
    }

    void updateSystemBars(boolean yes) {
        if (immersive == yes) return;
        immersive = yes;
        DisplayRoute.immersive(getWindow(), yes);
    }

    void deliver(Runnable work) {
        main.post(() -> { if (!isFinishing() && !isDestroyed()) work.run(); });
    }

    private final Runnable syncDiscovery = () -> discovery.setVisible(active && !isFinishing() &&
            (sheets.networkVisible() || (!sheets.visible() && !inMovie() &&
                    browser.page.section == Browser.Section.LAN)));

    // Coalesce transient pages while moving from a dialog to a folder.
    void updateDiscovery() {
        main.removeCallbacks(syncDiscovery);
        if (active) main.post(syncDiscovery);
    }

    void devicesChanged() {
        sheets.devicesChanged();
        if (browser.page.section == Browser.Section.LAN) browser.reload();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!active) return;
            long now = SystemClock.uptimeMillis();
            boolean update = now > nextClock;
            if (update) nextClock = now + 10000;
            if (!message.isEmpty() && now >= messageUntil) {
                message = "";
                update = true;
            }
            if (inMovie()) {
                if (panel == Panel.NONE && controls && playback.playing() && now >= hideAt &&
                        !sheets.visible() && playback.error.isEmpty()) {
                    controls = false;
                    update = true;
                }
                if (now >= nextSave) {
                    playback.save();
                    nextSave = now + 8000;
                }
                if (controls || playback.loading()) update = true;
                else remote.updateProgress();
            }
            if (update) refresh();
            main.postDelayed(this, inMovie() ? 300 : 600);
        }
    };

    boolean animateHome() {
        return active && panel == Panel.NONE && !inMovie() && browser.home() && !sheets.visible();
    }

    boolean inMovie() { return playback != null && playback.item != null; }
    boolean dual() {
        float aspect = route.stage != null ? route.stage.outputAspect() : Projection.ASPECT;
        return panel == Panel.CALIBRATION || projection.dual(aspect);
    }
    boolean panning() {
        return inMovie() && panel == Panel.NONE && !controls && projection.mode.spherical();
    }

    @Override public void refresh() {
        if (remote == null || !active || isDestroyed()) return;
        if (route.stage != null) route.stage.sync();
        remote.update();
    }

    void setShowContinueOnHome(boolean show) {
        library.setShowContinueOnHome(show);
        refresh();
    }

    void pictureChanged() {
        library.saveOptions(projection);
        refresh();
    }

    void centerCursor() { cursorX = 800; cursorY = 450; }

    void point(float x, float y) {
        cursorX = Projection.clamp(x, 12, 1588);
        cursorY = Projection.clamp(y, 12, 888);
        hideAt = SystemClock.uptimeMillis() + 4200;
        if (route.stage != null) route.stage.hud.invalidate();
    }

    void move(float dx, float dy) {
        if (panning()) {
            projection.pan(-dx * projection.fov / 320f, dy * projection.fov / 320f);
            if (route.stage != null) route.stage.sync();
            return;
        }
        if (inMovie() && !controls) showControls();
        float speed = Math.min(6.8f, 3.3f + (Math.abs(dx) + Math.abs(dy)) * .14f);
        point(cursorX + dx * speed, cursorY + dy * speed);
    }

    void press() {
        if (route.stage != null) route.stage.hud.activate();
    }

    long shownPosition() { return touchSeek >= 0 ? touchSeek : playback.position(); }

    void beginPhoneScrub() {
        if (route.external()) hidePlaybackOverlay();
    }

    private void hidePlaybackOverlay() {
        if (panel != Panel.NONE || !playback.error.isEmpty()) return;
        controls = false;
        message = "";
        refresh();
    }

    // Scrub only the timeline while fingers are down. A single seek on release
    // avoids reopening a remote file on every movement event.
    void previewSeek(long target) {
        if (!inMovie() || playback.duration() == 0) return;
        touchSeek = Math.min(playback.duration(), Math.max(0, target));
        showControls();
    }

    void finishSeek(boolean apply) {
        if (touchSeek < 0) return;
        long target = touchSeek;
        touchSeek = -1;
        if (apply && inMovie()) playback.seek(target);
        refresh();
    }

    void zoomBy(float multiplier) {
        if (multiplier <= 0 || (!inMovie() && panel != Panel.PICTURE)) return;
        projection.setScale(projection.scale() * (projection.mode.spherical() ? 1f / multiplier : multiplier));
        pictureChanged();
    }

    void showControls() {
        controls = true;
        hideAt = SystemClock.uptimeMillis() + 4500;
        refresh();
    }

    void toggleControls() {
        if (controls && playback.error.isEmpty()) {
            controls = false;
            refresh();
        } else showControls();
    }

    void picture() {
        panel = Panel.PICTURE;
        centerCursor();
        showControls();
    }

    void calibrate() {
        if (panel == Panel.CALIBRATION) { back(); return; }
        beforeCalibration = panel;
        panel = Panel.CALIBRATION;
        centerCursor();
        showControls();
    }

    void recenter() {
        tracking.recenter();
        projection.recenter();
        centerCursor();
        notifyUser(inMovie() && projection.mode.spherical() ? "视角已回正" : "指针已回中");
    }

    void onReturnTo2D() {
        if (panel == Panel.CALIBRATION) panel = beforeCalibration;
        message = "";
        library.saveOptions(projection);
        centerCursor();
    }

    void setOutput(Projection.Output output) {
        if (panel == Panel.CALIBRATION && output != Projection.Output.DUAL) panel = beforeCalibration;
        projection.selectOutput(output);
        pictureChanged();
    }

    void toggleOutput() {
        setOutput(dual() ? Projection.Output.MONO : Projection.Output.DUAL);
        notifyUser(dual() ? "3D 左右双屏  ·  请将眼镜切到 3D" : "2D 单画面");
    }

    void setMode(Projection.Mode mode) {
        if (!mode.spherical()) tracking.stop();
        else tracking.recenter();
        projection.setMode(mode);
        if (!inMovie()) nextMode = mode;
        if (inMovie()) playback.save();
        showControls();
        if (mode.stereo() && dual()) notifyUser("左右双屏  ·  请将眼镜切到 3D 模式");
        else if (mode.stereo()) notifyUser("单眼预览  ·  点「切到 3D」开启左右双屏");
        else notifyUser(dual() ? "2D 片源  ·  双眼同画面" : "2D 片源  ·  单画面输出");
    }

    void resetPicture() {
        tracking.recenter();
        projection.setIpd(Projection.DEFAULT_IPD);
        projection.packing = Projection.Packing.AUTO;
        projection.swap = false;
        projection.zoom = 1;
        projection.fov = 85;
        projection.output = Projection.Output.AUTO;
        projection.recenter();
        pictureChanged();
    }

    void open(MediaRef media) {
        touchSeek = -1;
        SmbShare.Account account = null;
        if (media.remote()) {
            Library.Source source = library.source(media.origin());
            if (source == null) { notifyUser("共享已移除，请重新添加"); return; }
            account = library.account(source);
            if (account == null) {
                sheets.unlock(source, () -> open(media));
                return;
            }
        }
        panel = Panel.NONE;
        message = "";
        centerCursor();
        route.userPlaybackChange();
        tracking.stop();
        Projection.Mode mode = nextMode;
        nextMode = null;
        playback.open(media, account, mode);
        updateDiscovery();
        showControls();
        if (projection.mode.stereo() && dual()) notifyUser("请将眼镜切到 3D 模式");
    }

    void visit(Browser.Section section) {
        touchSeek = -1;
        tracking.stop();
        if (inMovie()) playback.stop();
        panel = Panel.NONE;
        browser.visit(section);
    }

    void exitMovie() {
        touchSeek = -1;
        tracking.stop();
        playback.stop();
        panel = Panel.NONE;
        message = "";
        updateDiscovery();
        centerCursor();
        if (browser.page.section == Browser.Section.HISTORY) browser.reload();
        refresh();
    }

    void togglePlay() {
        if (!inMovie()) { press(); return; }
        route.userPlaybackChange();
        if (!playback.error.isEmpty() && playback.item.remote()) {
            Library.Source src = library.source(playback.item.origin());
            if (src != null && library.account(src) == null) {
                MediaRef retry = playback.item;
                sheets.unlock(src, () -> open(retry));
                return;
            }
        }
        playback.toggle();
        showControls();
    }

    void skip(int delta) {
        if (inMovie()) {
            hidePlaybackOverlay();
            playback.skip(delta);
        } else if (!browser.home()) browser.byPage(Integer.signum(delta));
    }

    void back() {
        if (dimmed) { dim(false); return; }
        if (panel != Panel.NONE) {
            panel = panel == Panel.CALIBRATION ? beforeCalibration : Panel.NONE;
            centerCursor();
            showControls();
        } else if (inMovie()) exitMovie();
        else if (!browser.home()) browser.back();
        else if (remote.isExpanded()) remote.expand(false);
        else { centerCursor(); refresh(); }
    }

    private void systemBack() {
        if (!dimmed && panel == Panel.NONE && !inMovie() && browser.home() && !remote.isExpanded()) finish();
        else back();
    }

    // API 28–32 fallback. Newer Android versions use OnBackInvokedDispatcher in onCreate.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { systemBack(); }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> togglePlay();
            case KeyEvent.KEYCODE_MEDIA_PLAY -> playback.play();
            case KeyEvent.KEYCODE_MEDIA_PAUSE -> playback.pause();
            case KeyEvent.KEYCODE_MEDIA_REWIND -> skip(-10);
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> skip(10);
            case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> press();
            case KeyEvent.KEYCODE_DPAD_LEFT -> move(-14, 0);
            case KeyEvent.KEYCODE_DPAD_RIGHT -> move(14, 0);
            case KeyEvent.KEYCODE_DPAD_UP -> move(0, -12);
            case KeyEvent.KEYCODE_DPAD_DOWN -> move(0, 12);
            default -> { return super.onKeyDown(keyCode, event); }
        }
        return true;
    }

    void dim(boolean value) {
        dimmed = value;
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.screenBrightness = value ? .02f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(params);
        remote.adapt();
        refresh();
    }

    void pick(boolean tree) {
        Intent pick = new Intent(tree ? Intent.ACTION_OPEN_DOCUMENT_TREE : Intent.ACTION_OPEN_DOCUMENT);
        if (!tree) {
            pick.setType("video/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
        }
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, tree ? PICK_TREE : PICK_FILE);
        } catch (android.content.ActivityNotFoundException e) {
            notifyUser("请启用系统文件选择器");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        boolean tree = requestCode == PICK_TREE;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            Toast.makeText(this, "此来源只能临时访问", Toast.LENGTH_SHORT).show();
        }
        int id = ++pickerGeneration;
        workers.execute(() -> {
            try {
                MediaRef ref = library.describe(tree ? Library.treeRoot(uri) : uri);
                deliver(() -> {
                    if (pickerGeneration != id) return;
                    if (tree) {
                        browser.openSource(library.addFolder(uri, ref.name()));
                    } else open(ref);
                });
            } catch (Exception e) {
                deliver(() -> notifyUser("读取失败，请重新选择"));
            }
        });
    }

    @Override public void notifyUser(String text) {
        message = text;
        messageUntil = SystemClock.uptimeMillis() + 2900;
        refresh();
    }

    @Override public void mediaError(String text) {
        showControls();
        if (!route.external()) Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    @Override public void onEnded() {
        // The old position may reach the end while the user is choosing a new one.
        if (!playback.skipping() && (!route.external() || !remote.seekingOnPhone())) showControls();
    }
}
