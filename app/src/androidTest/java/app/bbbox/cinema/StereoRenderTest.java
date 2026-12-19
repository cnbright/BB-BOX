package app.bbbox.cinema;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.MotionEvent;
import android.widget.SeekBar;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Checks decoded OpenGL pixels and the independently rendered control overlay. */
@RunWith(AndroidJUnit4.class)
public class StereoRenderTest {
    private ActivityScenario<MainActivity> scenario;
    private static final int W=1280,H=720;
    private File fixture, longFixture;
    private SharedPreferences prefs;
    private String historyBefore;

    @Before public void launch() throws Exception {
        Context target=InstrumentationRegistry.getInstrumentation().getTargetContext();
        // The API 35 emulator can decode this HEVC stream despite its declared level.
        boolean hevc=Boolean.parseBoolean(InstrumentationRegistry.getArguments().getString("hevcLevel61"));
        String name=hevc ? "eyes_hevc61_sbs.mp4" : "eyes_sbs.mp4";
        prefs=target.getSharedPreferences("cinema",Context.MODE_PRIVATE);
        historyBefore=prefs.getString("history",null);
        fixture=copyFixture(name);
        scenario=ActivityScenario.launch(MainActivity.class);
        scenario.onActivity(a -> {
            a.resetPicture();
            a.projection.output=Projection.Output.DUAL;
            a.open(new MediaRef("file",Uri.fromFile(fixture).toString(),name,fixture.length(),false));
        });
        waitFor(a -> !a.playback.error.isEmpty() || (a.playback.videoWidth==1920 && a.playback.position()>200));
        scenario.onActivity(a -> {
            assertEquals("",a.playback.error);
            assertTrue("Playback should advance without a manual retry",a.playback.playing());
        });
        // The playback clock can advance before the newly created presentation has
        // dequeued its first frame. Validate that frame while decoding is active.
        requireImage(b -> red(b,150) && blue(b,830)).recycle();
        scenario.onActivity(a -> a.playback.pause());
        requireImage(b -> red(b,150) && blue(b,830)).recycle();
    }

    private static File copyFixture(String name) throws Exception {
        Context test=InstrumentationRegistry.getInstrumentation().getContext();
        Context target=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File file=File.createTempFile("eyes-",".mp4",target.getCacheDir());
        try(InputStream in=test.getAssets().open(name);
            FileOutputStream out=new FileOutputStream(file)) {
            byte[] data=new byte[4096];
            int n;
            while((n=in.read(data))!=-1) out.write(data,0,n);
        }
        return file;
    }

    @After public void close() {
        try {
            if (scenario!=null) {
                scenario.onActivity(a -> {a.exitMovie(); a.resetPicture();});
                scenario.close();
            }
        } finally {
            if (prefs!=null) prefs.edit().putString("history",historyBefore).apply();
            if (fixture!=null) fixture.delete();
            if (longFixture!=null) longFixture.delete();
        }
    }

    @Test public void leavingStereoPlaybackRestoresFlatLibraryButRetainsMovieFormat() {
        scenario.onActivity(a -> {
            MediaRef movie=a.playback.item;
            assertEquals(Projection.Mode.SBS,a.projection.mode);
            a.projection.output=Projection.Output.AUTO;
            a.exitMovie();
            assertEquals(Projection.Mode.FLAT,a.projection.mode);
            assertEquals(a.route.stage.outputAspect()>=2.9f,a.dual());
            assertEquals(Projection.Mode.SBS,new Library(a).find(movie).mode());
        });
    }

    private void waitFor(Predicate<MainActivity> test) {
        long until=SystemClock.elapsedRealtime()+12000;
        boolean[] pass={false};
        do {
            scenario.onActivity(a -> pass[0]=test.test(a));
            if (pass[0]) return;
            SystemClock.sleep(90);
        } while (SystemClock.elapsedRealtime()<until);
        fail("Timed out waiting for renderer or video");
    }

    private Bitmap pixels() throws Exception {
        AtomicReference<VideoLayer> source=new AtomicReference<>();
        scenario.onActivity(a -> source.set((VideoLayer)a.route.stage.getChildAt(0)));
        Bitmap out=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        CountDownLatch latch=new CountDownLatch(1);
        AtomicInteger status=new AtomicInteger(-1);
        PixelCopy.request(source.get(),out,r -> {
            status.set(r);
            latch.countDown();
        },new Handler(Looper.getMainLooper()));
        assertTrue("Copy callback",latch.await(4,TimeUnit.SECONDS));
        if(status.get()!=PixelCopy.SUCCESS) out.eraseColor(Color.BLACK);
        return out;
    }

    private Bitmap requireImage(Predicate<Bitmap> check) throws Exception {
        long until=SystemClock.elapsedRealtime()+5200;
        int left=0,right=0;
        do {
            SystemClock.sleep(110);
            Bitmap b=pixels();
            if(check.test(b)) return b;
            left=b.getPixel(150,H/2);
            right=b.getPixel(830,H/2);
            b.recycle();
        } while (SystemClock.elapsedRealtime()<until);
        throw new AssertionError("Unexpected decoded pixels, left="+Integer.toHexString(left)
                +", right="+Integer.toHexString(right));
    }

    private static boolean red(Bitmap b,int x) {
        int v=b.getPixel(x,H/2);
        return Color.red(v)-Color.blue(v)>60;
    }
    private static boolean blue(Bitmap b,int x) {
        int v=b.getPixel(x,H/2);
        return Color.blue(v)-Color.red(v)>60;
    }

    private static float center(Bitmap b,int start) {
        int n=0,total=0;
        for (int x=start; x<start+W/2; x++) {
            int v=b.getPixel(x,H/2);
            if (Color.green(v)>205) {total+=x; n++;}
        }
        return n==0 ? -1 : (float)total/n-start;
    }

    private static int stripeWidth(Bitmap b) {
        int count=0;
        for(int x=0;x<W/2;x++) if(Color.green(b.getPixel(x,H/2))>205) count++;
        return count;
    }

    @Test public void orientationSwapAndIpdAreVisibleInPixelCopy() throws Exception {
        Bitmap normal=requireImage(b -> center(b,0)>0);
        assertTrue("top of movie should be yellow",Color.red(normal.getPixel(159,23))>200);
        assertTrue("bottom of movie should be green",Color.red(normal.getPixel(159,H-23))<40);
        float l=center(normal,0),r=center(normal,W/2);
        assertEquals(319.5f,l,2);
        assertEquals(l,r,1);
        scenario.onActivity(a -> { a.projection.setIpd(74);a.pictureChanged(); });
        Bitmap shifted=requireImage(b -> center(b,0)<l-10 && center(b,W/2)>r+10);
        assertEquals(16,l-center(shifted,0),1.5);
        assertEquals(16,center(shifted,W/2)-r,1.5);
        scenario.onActivity(a -> {a.projection.swap=true; a.pictureChanged();});
        Bitmap swapped=requireImage(b -> blue(b,150) && red(b,830));
        assertEquals(center(shifted,0),center(swapped,0),1);
        normal.recycle(); shifted.recycle(); swapped.recycle();
    }

    @Test public void monoAndDuplicated2dUseTheCorrectSource() throws Exception {
        scenario.onActivity(a -> a.setMode(Projection.Mode.FLAT));
        requireImage(b -> red(b,100) && blue(b,500) && red(b,740) && blue(b,1140)).recycle();
        scenario.onActivity(a -> {a.projection.output=Projection.Output.MONO; a.pictureChanged();});
        requireImage(b -> red(b,500) && blue(b,740)).recycle();
        scenario.onActivity(a -> a.setMode(Projection.Mode.SBS));
        requireImage(b -> red(b,150) && red(b,1100)).recycle();
    }

    private static void signal(MainActivity a, int width, boolean expectReturn) {
        boolean returned=a.projection.externalSignal(width,1080);
        if (returned) a.onReturnTo2D();
        a.refresh();
        assertEquals(expectReturn,returned);
        assertEquals(Projection.Mode.SBS,a.projection.mode);
    }

    private static void tapRemote(MainActivity app, String label) {
        Remote phone=app.remote;
        for (int i=0; i<phone.getChildCount(); i++) {
            android.view.View button=phone.getChildAt(i);
            if (!label.contentEquals(String.valueOf(button.getContentDescription()))) continue;
            assertTrue(button.isShown());
            float x=(button.getLeft()+button.getRight())*.5f;
            float y=(button.getTop()+button.getBottom())*.5f;
            long now=SystemClock.uptimeMillis();
            for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
                try { assertTrue(phone.dispatchTouchEvent(event)); } finally { event.recycle(); }
            }
            return;
        }
        fail("Missing handset control: "+label);
    }

    @Test public void glassesReturnTo2DAndManualSwitchKeepStereoSource() throws Exception {
        boolean[] normal={false};
        scenario.onActivity(a -> {
            if (!a.route.external()) return;
            android.view.Display.Mode mode=a.route.active().getMode();
            normal[0]=mode.getPhysicalWidth()==1920 && mode.getPhysicalHeight()==1080;
        });
        assumeTrue("Requires a 1920x1080 presentation display",normal[0]);

        // Start from the two-eye frame and explicit DUAL choice established in launch().
        scenario.onActivity(a -> {
            signal(a,3840,false);
            assertTrue(a.dual());
            signal(a,1920,true);
            assertFalse(a.dual());
        });
        requireImage(b -> red(b,150) && red(b,1100)).recycle();

        scenario.onActivity(a -> {
            tapRemote(a,"切到 3D");
        });
        waitFor(MainActivity::dual);
        scenario.onActivity(a -> {
            signal(a,1920,false); // A duplicate report must preserve the manual choice.
            assertTrue(a.dual());
        });
        requireImage(b -> red(b,150) && blue(b,830)).recycle();
        scenario.onActivity(a -> {
            tapRemote(a,"切到 2D");
        });
        waitFor(a -> !a.dual());
        scenario.onActivity(a -> {
            assertFalse(a.dual());
            assertEquals(Projection.Mode.SBS,a.projection.mode);
        });
        requireImage(b -> red(b,150) && red(b,1100)).recycle();

        scenario.onActivity(a -> {
            a.setOutput(Projection.Output.AUTO);
            signal(a,3840,false);
            a.calibrate();
            assertEquals(MainActivity.Panel.CALIBRATION,a.panel);
            signal(a,1920,true);
            assertEquals(MainActivity.Panel.NONE,a.panel);
            assertFalse(a.dual());
        });
        requireImage(b -> red(b,150) && red(b,1100)).recycle();
    }

    @Test public void equirectangularMappingPanningAndReturn() throws Exception {
        scenario.onActivity(a -> a.setMode(Projection.Mode.VR180));
        Bitmap first=requireImage(b -> stripeWidth(b)>29);
        int width=stripeWidth(first);
        assertTrue(red(first,140)); assertTrue(blue(first,840));
        scenario.onActivity(a -> a.setMode(Projection.Mode.VR360));
        Bitmap full=requireImage(b -> stripeWidth(b)>width*1.75);
        assertEquals(2f,(float)stripeWidth(full)/width,.15);
        scenario.onActivity(a -> {a.projection.pan(40,0);a.refresh();});
        requireImage(b -> center(b,0)>=0 && center(b,0)<110).recycle();
        scenario.onActivity(MainActivity::recenter);
        requireImage(b -> Math.abs(center(b,0)-319.5f)<2).recycle();
        scenario.onActivity(a -> {a.setMode(Projection.Mode.VR180);a.projection.pan(80,0);a.refresh();});
        requireImage(b -> Color.red(b.getPixel(545,H/2))<10 && red(b,110)).recycle();
        first.recycle(); full.recycle();
    }

    private static void gesture(TouchPad pad, int action, float x, float span) {
        float density=pad.getResources().getDisplayMetrics().density;
        int n = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP ? 1 : 2;
        MotionEvent.PointerProperties[] ids=new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] points=new MotionEvent.PointerCoords[n];
        for (int i=0;i<n;i++) {
            ids[i]=new MotionEvent.PointerProperties();
            ids[i].id=i;
            ids[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            points[i]=new MotionEvent.PointerCoords();
            points[i].x=(140+x+(i==0 ? -.5f : .5f)*span)*density;
            points[i].y=80*density;
            points[i].pressure=1;
        }
        long now=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(now,now,action,n,ids,points,0,0,1,1,0,0,
                android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        try { assertTrue(pad.onTouchEvent(e)); }
        finally { e.recycle(); }
    }

    private static void startGesture(TouchPad pad) {
        gesture(pad,MotionEvent.ACTION_DOWN,0,80);
        gesture(pad,MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),0,80);
    }

    private static void endGesture(TouchPad pad, float x, float span) {
        gesture(pad,MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),x,span);
        gesture(pad,MotionEvent.ACTION_UP,x,span);
    }

    @Test public void fineIpdDragsAccumulateAndPinchingDoesNotSeek() {
        scenario.onActivity(a -> {
            TouchPad pad = new TouchPad(a);
            a.calibrate();
            startGesture(pad);
            for (int i=1;i<=120;i++) gesture(pad,MotionEvent.ACTION_MOVE,i*.3f,80);
            endGesture(pad,36,80);
            assertEquals(67,a.projection.ipd,0);
            a.back();
            long at=a.playback.position();
            startGesture(pad);
            gesture(pad,MotionEvent.ACTION_MOVE,11,80);
            assertTrue(a.shownPosition()>at+2400);
            assertEquals(at,a.playback.position());
            gesture(pad,MotionEvent.ACTION_MOVE,11,112);
            endGesture(pad,11,112);
            assertEquals(1.4f,a.projection.zoom,.02f);
            assertEquals(at,a.shownPosition());
            assertEquals(at,a.playback.position());
        });
    }

    @Test public void scrubbingCommitsOnLiftAndCancelsOnInterrupt() {
        scenario.onActivity(a -> {
            TouchPad pad = new TouchPad(a);
            long at=a.playback.position();
            startGesture(pad);
            gesture(pad,MotionEvent.ACTION_MOVE,10,80);
            gesture(pad,MotionEvent.ACTION_CANCEL,10,80);
            assertEquals(at,a.shownPosition());
            startGesture(pad);
            for(int i=1;i<=40;i++) gesture(pad,MotionEvent.ACTION_MOVE,i*.5f,80);
            assertEquals(at,a.playback.position());
            assertEquals(at+4800,a.shownPosition(),5);
            endGesture(pad,20,80);
            assertEquals(at+4800,a.playback.position(),5);
        });
    }

    private static SeekBar timeline(MainActivity a) {
        for (int i=0; i<a.remote.getChildCount(); i++) {
            if (a.remote.getChildAt(i) instanceof SeekBar bar) return bar;
        }
        throw new AssertionError("Missing phone timeline");
    }

    private static void touchTimeline(SeekBar bar, long down, int action, float fraction) {
        float x=bar.getPaddingLeft()+fraction*(bar.getWidth()-bar.getPaddingLeft()-bar.getPaddingRight());
        MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,bar.getHeight()/2f,0);
        try { assertTrue(bar.dispatchTouchEvent(event)); }
        finally { event.recycle(); }
    }

    private static long grabThumb(SeekBar bar) {
        long down=SystemClock.uptimeMillis();
        // Android preserves the finger's offset from the thumb when dragging.
        touchTimeline(bar,down,MotionEvent.ACTION_DOWN,(float)bar.getProgress()/bar.getMax());
        return down;
    }

    // PixelCopy of the video surface alone cannot detect overlay text, controls or a cursor.
    private static boolean clearOverlay(MainActivity a) {
        CinemaHud hud=a.route.stage.hud;
        assertTrue(hud.getWidth()>0 && hud.getHeight()>0);
        Bitmap drawn=Bitmap.createBitmap(640,180,Bitmap.Config.ARGB_8888);
        Bitmap blank=Bitmap.createBitmap(640,180,Bitmap.Config.ARGB_8888);
        try {
            Canvas c=new Canvas(drawn);
            c.scale(640f/hud.getWidth(),180f/hud.getHeight());
            hud.draw(c);
            return drawn.sameAs(blank);
        } finally { drawn.recycle(); blank.recycle(); }
    }

    @Test public void tenSecondButtonsKeepVideoClearWhenPausedOrPlaying() throws Exception {
        String name="eyes_36s_sbs.mp4";
        longFixture=copyFixture(name);
        scenario.onActivity(a -> a.open(new MediaRef("file",Uri.fromFile(longFixture).toString(),
                name,longFixture.length(),false)));
        waitFor(a -> a.playback.duration()>35000 && a.playback.position()>200 && !a.playback.loading());
        scenario.onActivity(a -> {
            a.playback.pause();
            a.playback.seek(4500);
        });
        waitFor(a -> !a.playback.loading());
        scenario.onActivity(a -> {
            a.notifyUser("旧提示");
            a.showControls();
            assertFalse(clearOverlay(a));
            tapRemote(a,"前进十秒");
        });
        waitFor(a -> !a.playback.loading() && a.playback.position()>14000);
        scenario.onActivity(a -> {
            assertEquals(14500,a.playback.position(),50);
            assertFalse(a.playback.playing());
            assertTrue(clearOverlay(a));
            tapRemote(a,"后退十秒");
        });
        waitFor(a -> !a.playback.loading() && a.playback.position()<5000);
        scenario.onActivity(a -> {
            assertEquals(4500,a.playback.position(),50);
            assertTrue(clearOverlay(a));
            a.playback.play();
            a.skip(10);
            assertTrue(a.playback.loading());
            assertTrue("No spinner on skip",clearOverlay(a));
            a.skip(10);
            assertTrue(clearOverlay(a));
            a.skip(-10);
            assertTrue(clearOverlay(a));
        });
        waitFor(a -> !a.playback.loading() && a.playback.position()>14500);
        scenario.onActivity(a -> {
            assertTrue(a.playback.playing());
            assertTrue(a.playback.position()<20000);
            assertTrue(clearOverlay(a));
            a.playback.subtitle="字幕";
            assertFalse(clearOverlay(a));
            a.playback.subtitle="";
            a.press();
            assertFalse("Explicit taps reopen the menu",clearOverlay(a));
            // The in-video forward button uses the same quiet seek path.
            a.point(333,786);
            a.press();
            assertTrue(a.playback.position()>24000);
            assertTrue(clearOverlay(a));
        });
        waitFor(a -> !a.playback.loading());
        scenario.onActivity(a -> {
            assertFalse(a.playback.skipping());
            a.playback.seek(2300);
            assertFalse("Unrelated buffering remains visible",clearOverlay(a));
        });
    }

    @Test public void tenSecondSkipClampsAtBothEndsWithoutOpeningMenu() {
        scenario.onActivity(a -> {
            a.skip(-10);
            assertEquals(0,a.playback.position());
            assertFalse(a.playback.playing());
            assertTrue(clearOverlay(a));
            a.playback.play();
            a.skip(10); // The short fixture is nine seconds.
            assertTrue(clearOverlay(a));
        });
        waitFor(a -> a.playback.ended());
        scenario.onActivity(a -> {
            assertTrue(clearOverlay(a));
            assertFalse(a.playback.skipping());
            a.skip(-10);
            assertTrue(clearOverlay(a));
        });
        waitFor(a -> a.playback.playing() && !a.playback.loading());
        scenario.onActivity(a -> {
            a.route.select(0);
            a.playback.pause();
        });
        waitFor(a -> !a.route.external() && !a.playback.loading() && a.route.stage.hud.getWidth()>0);
        scenario.onActivity(a -> {
            a.showControls();
            a.skip(-10);
            assertTrue("Phone preview during seek",clearOverlay(a));
        });
        waitFor(a -> !a.playback.loading());
        scenario.onActivity(a -> {
            assertTrue(clearOverlay(a));
            a.onEnded();
            assertFalse("A natural end still opens controls",clearOverlay(a));
        });
    }

    @Test public void phoneTimelineKeepsGlassesClearThroughSeekAndBuffering() {
        boolean[] external={false};
        scenario.onActivity(a -> external[0]=a.route.external());
        assumeTrue("Requires a presentation display",external[0]);
        scenario.onActivity(a -> {
            a.setMode(Projection.Mode.VR180);
            a.message="";
            a.toggleControls();
            a.playback.play();
            assertTrue(a.panning());
            assertTrue(clearOverlay(a));
            SeekBar bar=timeline(a);
            long down=grabThumb(bar);
            touchTimeline(bar,down,MotionEvent.ACTION_MOVE,.6f);
            a.refresh();
            assertEquals(.6f,(float)bar.getProgress()/bar.getMax(),.01f);
            assertTrue("Wait for release before seeking",a.playback.position()<4000);
            assertTrue("Dragging",clearOverlay(a));
            touchTimeline(bar,down,MotionEvent.ACTION_UP,.6f);
            assertTrue("Exercise the buffering overlay",a.playback.loading());
            assertTrue("Release and buffering",clearOverlay(a));
            assertTrue(a.panning());
        });
        waitFor(a -> !a.playback.loading() && a.playback.position()>5500);
        scenario.onActivity(a -> {
            assertTrue(a.playback.playing());
            assertTrue("Playback resumed",clearOverlay(a));
            a.playback.subtitle="字幕";
            assertFalse("Subtitles remain visible",clearOverlay(a));
            a.playback.subtitle="";
            a.press();
            assertTrue(a.controls);
            assertFalse("Explicit menu action",clearOverlay(a));
        });
    }

    @Test public void pausedTimelineHidesTheExternalMenuButKeepsPhonePreviewControls() {
        scenario.onActivity(a -> {
            if (a.route.external()) {
                a.showControls();
                assertFalse(clearOverlay(a));
                SeekBar bar=timeline(a);
                long down=grabThumb(bar);
                touchTimeline(bar,down,MotionEvent.ACTION_MOVE,.4f);
                assertTrue("Already open menu should close",clearOverlay(a));
                assertEquals(.4f,(float)bar.getProgress()/bar.getMax(),.003f);
                long preview=a.playback.duration()*bar.getProgress()/bar.getMax();
                touchTimeline(bar,down,MotionEvent.ACTION_UP,.4f);
                assertFalse(a.playback.playing());
                assertEquals("Commit the time shown on the phone",preview,a.playback.position());
                assertEquals(3600,a.playback.position(),30);
                assertTrue(clearOverlay(a));
            }
        });
        waitFor(a -> !a.playback.loading());
        scenario.onActivity(a -> {
            if (a.route.external()) {
                assertTrue(clearOverlay(a));
                a.playback.seek(2200);
                assertTrue(a.playback.loading());
                assertFalse("Unrelated buffering still visible",clearOverlay(a));
                a.route.select(0);
            }
        });
        waitFor(a -> !a.route.external() && !a.playback.loading() && timeline(a).getWidth()>0);
        scenario.onActivity(a -> {
            if (a.controls) a.toggleControls();
            SeekBar bar=timeline(a);
            long down=grabThumb(bar);
            touchTimeline(bar,down,MotionEvent.ACTION_MOVE,.3f);
            touchTimeline(bar,down,MotionEvent.ACTION_UP,.3f);
            assertTrue("Phone preview keeps its controls",a.controls);
            assertFalse(a.playback.playing());
            assertEquals(2700,a.playback.position(),50);
        });
    }

    @Test public void endCallbackDuringDragAndImmediateSecondDragKeepGlassesClear() {
        boolean[] external={false};
        scenario.onActivity(a -> external[0]=a.route.external());
        assumeTrue("Requires a presentation display",external[0]);
        scenario.onActivity(a -> {
            SeekBar bar=timeline(a);
            a.notifyUser("3D");
            long first=grabThumb(bar);
            touchTimeline(bar,first,MotionEvent.ACTION_MOVE,.8f);
            assertTrue("Clear any pending message",clearOverlay(a));
            // The original position can reach the end before the user lets go.
            a.onEnded();
            assertTrue("Do not reopen the menu under the finger",clearOverlay(a));
            touchTimeline(bar,first,MotionEvent.ACTION_UP,.8f);
            assertTrue(a.playback.loading());
            long second=grabThumb(bar);
            touchTimeline(bar,second,MotionEvent.ACTION_MOVE,.2f);
            assertTrue("Repeat drag while buffering",clearOverlay(a));
            touchTimeline(bar,second,MotionEvent.ACTION_UP,.2f);
            assertTrue(clearOverlay(a));
        });
        waitFor(a -> !a.playback.loading());
        scenario.onActivity(a -> {
            assertEquals(1800,a.playback.position(),30);
            assertTrue(clearOverlay(a));
            a.onEnded();
            assertFalse("Normal end still opens controls",clearOverlay(a));
        });
    }

    @Test public void mediaPlayerKeepsTimeWhileChangingPresentation() {
        scenario.onActivity(a -> {
            a.playback.seek(3750);
            a.route.select(0);
        });
        waitFor(a -> !a.route.external() && !a.playback.loading()
                && Math.abs(a.playback.position()-3750)<230);
        scenario.onActivity(a -> a.route.select(-1));
        waitFor(a -> a.route.stage!=null && !a.playback.loading() && a.playback.error.isEmpty());
        scenario.onActivity(a -> {
            assertEquals(3750,a.playback.position(),230);
            assertFalse(a.playback.playing());
            assertEquals(!a.route.displays().isEmpty(),a.route.external());
        });
    }
}
