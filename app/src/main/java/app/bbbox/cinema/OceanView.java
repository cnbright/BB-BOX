package app.bbbox.cinema;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;

/** Keep the expensive, interactive HUD display list static between animation frames. */
@android.annotation.SuppressLint("ViewConstructor")
final class OceanView extends View {
    private final MainActivity app;
    private final Runnable nextFrame = this::invalidate;

    OceanView(Context context, MainActivity app) {
        super(context);
        this.app = app;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(nextFrame);
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        removeCallbacks(nextFrame);
        if (app.inMovie() || app.panel == MainActivity.Panel.CALIBRATION) return;
        Abyss pair = app.stereoArt;
        boolean animate = pair != null && isShown() && getWindowVisibility()==VISIBLE
                && app.animateHome() && ValueAnimator.areAnimatorsEnabled();
        if (animate) app.ocean.advance(pair,SystemClock.uptimeMillis());
        int count = app.dual() ? 2 : 1;
        float w = getWidth()/(float)count;
        for (int eye=0; eye<count; eye++) {
            c.save();
            c.translate(eye*w,0);
            c.clipRect(0,0,w,getHeight());
            c.scale(w/1600,getHeight()/900f);
            Bitmap image=app.artwork;
            if (count==2 && pair!=null) image = eye==0 ? pair.left() : pair.right();
            app.ocean.draw(c,image,count==2 ? eye : -1,app.projection.shift());
            c.restore();
        }
        if (animate) {
            if (app.route.external() && !app.dimmed) app.remote.invalidate();
            postOnAnimationDelayed(nextFrame,24);
        }
    }
}
