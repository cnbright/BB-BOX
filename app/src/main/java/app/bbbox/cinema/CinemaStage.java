package app.bbbox.cinema;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;

/** Fits 16:9 or 32:9 content in the actual presentation window, including phone preview. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed explicitly with a controller, never inflated from XML.
final class CinemaStage extends FrameLayout {
    private final MainActivity app;
    final CinemaHud hud;
    final OceanView ocean;
    private VideoLayer video;
    private boolean disposed;
    private boolean wide;

    CinemaStage(Context context, MainActivity app, boolean external) {
        super(context);
        this.app = app;
        setBackgroundColor(0xff000000);
        ocean = new OceanView(context,app);
        addView(ocean, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        hud = new CinemaHud(context, app, external);
        addView(hud, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
    }

    float outputAspect() {
        return getHeight() < 1 ? Projection.ASPECT : (float)getWidth() / getHeight();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int width = MeasureSpec.getSize(wSpec), height = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(width, height);
        float ratio = (float)width / Math.max(1, height);
        wide = ratio >= 2.9f && (app.projection.dual(ratio) || app.panel == MainActivity.Panel.CALIBRATION);
        float content = Projection.ASPECT * (wide ? 2 : 1);
        int w = MeasureSpec.makeMeasureSpec(Math.min(width, Math.round(height * content)), MeasureSpec.EXACTLY);
        int h = MeasureSpec.makeMeasureSpec(Math.min(height, Math.round(width / content)), MeasureSpec.EXACTLY);
        ocean.measure(w, h);
        hud.measure(w, h);
        if (video != null) {
            video.measure(w, h);
            video.project(app.projection.frame(ratio));
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        if (w > 0 && h > 0) post(() -> { if (!disposed) app.refresh(); });
    }

    void sync() {
        if (disposed) return;
        if (app.inMovie() && video == null) {
            video = new VideoLayer(getContext(), app.playback);
            addView(video, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        } else if (!app.inMovie() && video != null) {
            VideoLayer old = video;
            video = null;
            old.dispose();
            removeView(old);
        }
        if (wide != (outputAspect() >= 2.9f && app.dual())) requestLayout();
        updateProjection();
        boolean showOcean = !app.inMovie() && app.panel != MainActivity.Panel.CALIBRATION;
        ocean.setVisibility(showOcean ? VISIBLE : GONE);
        if (showOcean) ocean.invalidate();
        hud.invalidate();
    }

    void updateProjection() {
        if (!disposed && video != null) video.project(app.projection.frame(outputAspect()));
    }

    void dispose() {
        disposed = true;
        if (video != null) video.dispose();
    }
}
