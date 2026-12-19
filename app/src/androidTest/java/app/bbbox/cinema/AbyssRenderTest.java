package app.bbbox.cinema;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.MotionEvent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AbyssRenderTest {
    private ActivityScenario<MainActivity> scenario;

    @Before public void start() {
        scenario = ActivityScenario.launch(MainActivity.class);
        long end = SystemClock.elapsedRealtime()+10000;
        boolean[] ready={false};
        do {
            scenario.onActivity(a -> ready[0]=a.stereoArt != null && a.route.stage!=null
                    && a.route.stage.hud.getWidth()>0);
            if(ready[0]) return;
            SystemClock.sleep(60);
        } while (SystemClock.elapsedRealtime()<end);
        fail("Stereo textures or presentation unavailable");
    }

    @After public void finish() {
        if (scenario != null) {
            scenario.onActivity(a -> { a.resetPicture(); a.setMode(Projection.Mode.FLAT); });
            scenario.close();
        }
    }

    private static Bitmap draw(MainActivity app) {
        CinemaHud hud=app.route.stage.hud;
        int width=app.dual()?3200:1600;
        Bitmap frame=Bitmap.createBitmap(width,900,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(frame);
        c.scale((float)width/hud.getWidth(),900f/hud.getHeight());
        app.route.stage.ocean.draw(c);
        hud.draw(c);
        return frame;
    }

    private static int firstWhite(Bitmap frame, int side, int y) {
        int left=side*1600;
        for (int x=40;x<220;x++)
            if (Color.red(frame.getPixel(left+x,y))>210) return x;
        throw new AssertionError("Missing play button");
    }

    private static int disparity(Abyss pair, int x, int y) {
        int min=Integer.MAX_VALUE, delta=0;
        for(int d=-17;d<=17;d++) {
            int err=0;
            for(int j=y-10;j<=y+10;j++) for(int i=x-14;i<=x+14;i++) {
                int l=pair.left().getPixel(i,j), r=pair.right().getPixel(i-d,j);
                err+=Math.abs(Color.blue(l)-Color.blue(r))+Math.abs(Color.green(l)-Color.green(r));
            }
            if(err<min) {min=err;delta=d;}
        }
        return delta;
    }

    @Test public void movingWhalePreservesSurfaceOrientation() {
        scenario.onActivity(a -> {
            WhaleRig rig = a.stereoArt.rig();
            float[] xy = new float[2*WhaleRig.COUNT];
            float minArea=Float.MAX_VALUE, minY=900, maxY=0;
            for (int step=0;step<240;step++) {
                rig.pose(step*.125,xy);
                int stride=2*(WhaleRig.COLS+1);
                float finY=xy[30*stride+86*2+1];
                minY=Math.min(minY,finY);
                maxY=Math.max(maxY,finY);
                for (int j=0;j<WhaleRig.ROWS;j++) for(int i=0;i<WhaleRig.COLS;i++) {
                    int k=j*stride+2*i;
                    minArea=Math.min(minArea,area(xy,k,k+2,k+stride));
                    minArea=Math.min(minArea,area(xy,k+stride+2,k+stride,k+2));
                }
            }
            android.util.Log.i("AbyssTest","minimum area="+minArea+" fin travel="+(maxY-minY));
            assertTrue("Surface folded: "+minArea, minArea>0);
            assertTrue(maxY-minY>30);
        });
    }

    private static float area(float[] v, int a, int b, int c) {
        return (v[b]-v[a])*(v[c+1]-v[a+1])-(v[b+1]-v[a+1])*(v[c]-v[a]);
    }

    @Test public void skyAndWhaleHaveOppositeDisparities() {
        scenario.onActivity(a -> {
            int water=disparity(a.stereoArt,1172,50);
            int whale=disparity(a.stereoArt,932,340);
            android.util.Log.i("AbyssTest","water="+water+" whale="+whale);
            assertTrue("surface disparity "+water, water<=-6);
            assertTrue("whale disparity "+whale,whale>=2 && whale<=7);
        });
    }

    private static void save(Bitmap frame, File dir, String name) {
        if (!InstrumentationRegistry.getArguments().containsKey("captureAbyss")) return;
        try (FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))) {
            assertTrue(frame.compress(Bitmap.CompressFormat.PNG,100,out));
        } catch (IOException e) { throw new AssertionError(e); }
    }

    @Test public void buttonsFloatInFrontAndMonoStaysCentered() {
        scenario.onActivity(a -> {
            a.resetPicture();
            a.message="";
            a.visit(Browser.Section.HOME);
            a.point(344,588);
            ArrayList<Library.Recent> old=new ArrayList<>(a.library.history);
            a.library.history.clear();
            try {
                a.library.history.add(new Library.Recent(new MediaRef("file","", "深海回响.mkv",0,false),
                        2292000,6156000,Projection.Mode.SBS,3840));
                a.projection.output=Projection.Output.MONO;
                Bitmap mono=draw(a);
                int center=firstWhite(mono,0,560);
                save(mono,a.getCacheDir(),"home-mono");
                if(a.route.external() && InstrumentationRegistry.getArguments().containsKey("captureAbyss")) {
                    Bitmap phone=Bitmap.createBitmap(a.remote.getWidth(),a.remote.getHeight(),Bitmap.Config.ARGB_8888);
                    a.remote.draw(new Canvas(phone));
                    save(phone,a.getCacheDir(),"phone");
                    phone.recycle();
                }
                mono.recycle();
                a.projection.output=Projection.Output.DUAL;
                Bitmap stereo=draw(a);
                int l=firstWhite(stereo,0,560),r=firstWhite(stereo,1,560);
                assertEquals(center+8,l,1);
                assertEquals(center-8,r,1);
                save(stereo,a.getCacheDir(),"home-stereo");
                stereo.recycle();
                a.projection.swap=true;
                Bitmap swapped=draw(a);
                assertEquals(l,firstWhite(swapped,0,560));
                assertEquals(r,firstWhite(swapped,1,560));
                swapped.recycle();
            } finally {
                a.library.history.clear();
                a.library.history.addAll(old);
            }
        });
    }

    private static void tap(CinemaHud view, int eye, float x, float y) {
        long time=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(time,time,action,(1600*eye+x)*view.getWidth()/3200f,
                    y*view.getHeight()/900f,0);
            try { assertTrue(view.onTouchEvent(e)); } finally { e.recycle(); }
        }
    }

    private static Bitmap homeDetails(MainActivity a) {
        // Only the home heading, playback progress and primary button. Exclude the clock,
        // animation and the independent history count below the buttons.
        CinemaHud hud=a.route.stage.hud;
        Bitmap out=Bitmap.createBitmap(600,440,Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(out);
        c.translate(-60,-190);
        c.scale(1600f/hud.getWidth(),900f/hud.getHeight());
        hud.draw(c);
        return out;
    }

    @Test public void homeResumeSettingHidesDetailsButKeepsHistory() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=29);
        MediaRef clip=new MediaRef("file","test:home","深海回响.mkv",0,false);
        android.content.SharedPreferences prefs=InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getSharedPreferences("cinema",android.content.Context.MODE_PRIVATE);
        String history=prefs.getString("history",null);
        boolean original=prefs.getBoolean("showContinueOnHome",true);
        boolean configured=prefs.contains("showContinueOnHome");
        try {
            prefs.edit().remove("showContinueOnHome").apply();
            scenario.onActivity(a -> {
                a.setOutput(Projection.Output.MONO);
                a.visit(Browser.Section.HOME);
                a.library.history.clear();
                assertTrue(a.library.showContinueOnHome());
                assertNull(a.library.homeRecent());
                a.library.remember(clip,2292000,6156000,Projection.Mode.SBS,false,3840);
                assertEquals(clip,a.library.homeRecent().item());
                a.sheets.picture();
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ArrayList<android.view.View> matches=new ArrayList<>();
                for(android.view.View root : android.view.inspector.WindowInspector.getGlobalWindowViews())
                    root.findViewsWithText(matches,"首页显示「继续播放」",android.view.View.FIND_VIEWS_WITH_TEXT);
                assertEquals(1,matches.size());
                android.widget.CheckBox toggle=(android.widget.CheckBox)matches.get(0);
                assertTrue(toggle.isChecked());
                if (InstrumentationRegistry.getArguments().containsKey("captureAbyss")) {
                    android.view.View dialog=toggle.getRootView();
                    Bitmap image=Bitmap.createBitmap(dialog.getWidth(),dialog.getHeight(),Bitmap.Config.ARGB_8888);
                    dialog.draw(new Canvas(image));
                    save(image,a.getCacheDir(),"resume-setting");
                    image.recycle();
                }
                toggle.performClick();
                assertFalse(toggle.isChecked());
                a.sheets.dismiss();
                assertNull(a.library.homeRecent());
                a.resetPicture();
                assertNull(a.library.homeRecent());
                Library reopened=new Library(a);
                assertNull(reopened.homeRecent());
                assertEquals(2292000,reopened.find(clip).position());
                a.setOutput(Projection.Output.MONO);
                Bitmap hidden=homeDetails(a);
                Library.Recent item=a.library.history.remove(0);
                Bitmap empty=homeDetails(a);
                assertTrue("Hidden home resembles the empty library",hidden.sameAs(empty));
                empty.recycle();
                a.library.history.add(item);
                a.setOutput(Projection.Output.DUAL);
                a.picture();
                draw(a).recycle();
                tap(a.route.stage.hud,1,800,752);
                assertTrue(new Library(a).showContinueOnHome());
                a.back();
                a.setOutput(Projection.Output.MONO);
                assertEquals(clip,a.library.homeRecent().item());
                Bitmap shown=homeDetails(a);
                assertFalse("Previous title and resume action return",hidden.sameAs(shown));
                hidden.recycle();
                shown.recycle();
            });
        } finally {
            android.content.SharedPreferences.Editor restore=prefs.edit().putString("history",history);
            if (configured) restore.putBoolean("showContinueOnHome",original);
            else restore.remove("showContinueOnHome");
            restore.apply();
        }
    }

    @Test public void bothPreviewHalvesHitTheSameTargetAtExtremeIpd() {
        scenario.onActivity(a -> {
            a.projection.output=Projection.Output.DUAL;
            a.projection.setIpd(76);
            for(int eye=0;eye<2;eye++) {
                a.visit(Browser.Section.HOME);
                draw(a).recycle();
                // Touch just inside the visible left/right edge of Local, outside its unshifted bounds.
                tap(a.route.stage.hud,eye,eye==0?75:510,764);
                assertEquals(Browser.Section.LOCAL,a.browser.page.section);
                a.back();
            }
            a.calibrate();
            draw(a).recycle();
            tap(a.route.stage.hud,1,552,760);
            assertEquals(75.5f,a.projection.ipd,.01f);
            a.back();
        });
    }
}
