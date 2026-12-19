package app.bbbox.cinema;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectionTest {
    private static final float EPS = .00005f;
    private final Projection p = new Projection();

    @Test public void fullAndHalfWidthKeepSameScreenShape() {
        p.mode=Projection.Mode.SBS;
        p.videoAspect=32f/9;
        assertEquals(16f/9,p.movieAspect(),EPS);
        p.videoAspect=16f/9;
        assertEquals(16f/9,p.movieAspect(),EPS);
        p.packing=Projection.Packing.FULL;
        assertEquals(8f/9,p.movieAspect(),EPS);
        p.videoAspect=3f;
        p.packing=Projection.Packing.HALF;
        assertEquals(3,p.movieAspect(),EPS);
    }

    @Test public void choosingSourceAndOutputIndependentlyWorksOnBothSignals() {
        assertFalse(p.dual(16f/9));
        assertTrue(p.dual(32f/9));
        for(Projection.Mode m:Projection.Mode.values()) {
            p.mode=m;
            p.output=Projection.Output.AUTO;
            assertEquals(m.stereo(),p.dual(16f/9));
            assertTrue(p.dual(32f/9));
            p.output=Projection.Output.MONO;
            assertFalse(p.dual(32f/9));
            p.output=Projection.Output.DUAL;
            Projection.Frame f=p.frame(16f/9);
            assertTrue(f.dual());
            assertEquals(m.stereo()?0:-1,f.sourceEye(0));
            assertEquals(m.stereo()?1:-1,f.sourceEye(1));
        }
    }

    @Test public void returningToNormalKeepsTheSourceAndUsesOneEye() {
        for (Projection.Mode mode : Projection.Mode.values()) {
            p.setMode(mode);
            p.swap = true;
            p.selectOutput(Projection.Output.AUTO);
            assertFalse(p.externalSignal(3840,1080));
            assertTrue(p.frame(32f/9).dual());
            assertFalse(p.externalSignal(0,0));
            p.disconnected();
            assertFalse(p.frame(16f/9).dual());
            assertTrue(p.externalSignal(1920,1080));
            Projection.Frame mono = p.frame(16f/9);
            assertFalse(mono.dual());
            assertEquals(mode, mono.mode());
            assertEquals(mode.stereo() ? 1 : -1, mono.sourceEye(0));
            assertFalse(p.externalSignal(1920,1080));
            assertFalse(p.frame(16f/9).dual());
        }
    }

    @Test public void releaseOldDualLockOnlyOnPhysicalDownshift() {
        p.setMode(Projection.Mode.SBS);
        p.selectOutput(Projection.Output.DUAL);
        p.externalSignal(3840,1080);
        assertTrue(p.externalSignal(1920,1080));
        assertEquals(Projection.Output.AUTO,p.output);
        assertFalse(p.dual(32f/9)); // The old window may still be on screen.
        p.selectOutput(Projection.Output.DUAL);
        assertFalse(p.externalSignal(1920,1080));
        assertTrue(p.dual(16f/9));
        p.selectOutput(Projection.Output.MONO);
        p.externalSignal(3840,1080);
        assertFalse(p.dual(32f/9));
        p.selectOutput(Projection.Output.AUTO);
        assertTrue(p.dual(32f/9));
    }

    @Test public void fixedWidthGlassesStillAllowAutomaticAndManualHalfSbs() {
        p.externalSignal(1920,1080);
        p.setMode(Projection.Mode.VR180);
        assertTrue(p.dual(16f/9));
        p.selectOutput(Projection.Output.MONO);
        assertFalse(p.dual(16f/9));
        p.disconnected();
        p.selectOutput(Projection.Output.DUAL);
        assertTrue(p.dual(16f/9));
    }

    @Test public void swapAffectsContentButDoesNotInvertSoftwareIpd() {
        p.mode=Projection.Mode.SBS;
        p.setIpd(69.4f);
        p.swap=true;
        Projection.Frame f=p.frame(16f/9);
        assertEquals(69.5f,p.ipd,EPS);
        assertEquals(1,f.sourceEye(0));
        assertEquals(0,f.sourceEye(1));
        assertTrue(f.offset(0)<0);
        assertEquals(0,f.offset(0)+f.offset(1),EPS);
        p.output=Projection.Output.MONO;
        assertEquals(0,p.frame(16f/9).offset(0),EPS);
        p.setIpd(-123);
        assertEquals(52,p.ipd,EPS);
        p.setIpd(123);
        assertEquals(76,p.ipd,EPS);
    }

    @Test public void moviesAndPortraitAreLetterboxedWithoutStretch() {
        p.videoAspect=2.35f;
        Projection.Frame f=p.frame(16f/9);
        assertEquals(1,f.fitX(),EPS);
        assertEquals((16f/9)/2.35,f.fitY(),EPS);
        p.videoAspect=.5625f;
        f=p.frame(16f/9);
        assertEquals(.5625f/(16f/9),f.fitX(),EPS);
        assertEquals(1,f.fitY(),EPS);
    }

    @Test public void boundariesAndWraparound() {
        p.setMode(Projection.Mode.VR180);
        p.pan(130,-100);
        assertEquals(90,p.yaw,EPS);
        assertEquals(-89,p.pitch,EPS);
        p.setMode(Projection.Mode.VR360);
        assertEquals(0,p.yaw,EPS);
        p.pan(185,17);
        assertEquals(-175,p.yaw,EPS);
        p.pan(-550,100);
        assertEquals(-5,p.yaw,EPS);
        assertEquals(89,p.pitch,EPS);
        p.recenter();
        assertEquals(0,p.pitch,EPS);
    }

    @Test public void cameraHasOrthonormalBasisIncludingRoll() {
        float[] m=new float[9];
        p.mode=Projection.Mode.VR360;
        for (int i=0;i<=360;i+=11) {
            p.yaw=i; p.pitch=40-i/6f; p.roll=i*2;
            VideoLayer.viewBasis(p.frame(16f/9),m);
            for(int a=0;a<3;a++) for(int b=0;b<3;b++) {
                float dot=0;
                for(int k=0;k<3;k++) dot+=m[3*a+k]*m[3*b+k];
                assertEquals(a==b?1:0,dot,EPS);
            }
        }
        p.yaw=90; p.pitch=p.roll=0;
        VideoLayer.viewBasis(p.frame(16f/9),m);
        assertArrayEquals(new float[]{0,0,-1, 0,1,0, 1,0,0},m,EPS);
    }

    @Test public void filenameHintsRequireRealFormatMarkers() {
        assertEquals(Projection.Mode.FLAT,Projection.detect("Snow.360p.1080p.mkv"));
        assertEquals(Projection.Mode.FLAT,Projection.detect("Lecture.180.mp4"));
        assertEquals(Projection.Mode.SBS,Projection.detect("风景.3D.左右.mkv"));
        assertEquals(Projection.Mode.SBS,Projection.detect("A movie.H-SBS.2025.mp4"));
        assertEquals(Projection.Mode.SBS,Projection.detect("Dunes.HSBS.mkv"));
        assertEquals(Projection.Mode.VR180,Projection.detect("Aurora_VR180_SBS.mp4"));
        assertEquals(Projection.Mode.VR360,Projection.detect("Beach-360-SBS.mp4"));
    }

    @Test public void headsetOffsetsAreIsolatedFrom2d() {
        p.head=new GtMotion.Pose(38,7,-20);
        assertEquals(0,p.frame(16f/9).yaw(),EPS);
        p.mode=Projection.Mode.VR180;
        p.pan(12,0);
        assertEquals(50,p.frame(16f/9).yaw(),EPS);
        assertEquals(7,p.frame(16f/9).pitch(),EPS);
        assertEquals(-20,p.frame(16f/9).roll(),EPS);
    }
}
