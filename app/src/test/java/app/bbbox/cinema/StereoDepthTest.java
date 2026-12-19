package app.bbbox.cinema;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class StereoDepthTest {
    @Test public void calibratedPlaneAndControlPlanesStayInOrder() {
        Projection p = new Projection();
        p.output = Projection.Output.DUAL;
        for (float mm = 52; mm <= 76; mm += .5f) {
            p.setIpd(mm);
            for (int eye = 0; eye < 2; eye++) {
                float base = p.frame(Projection.ASPECT).offset(eye)*1600;
                assertEquals(base, StereoDepth.offset(eye,p.shift(),0),.0001);
                float direction = eye == 0 ? 1 : -1;
                assertEquals(StereoDepth.BUTTON,
                        direction*(StereoDepth.offset(eye,p.shift(),StereoDepth.BUTTON)-base),.001);
            }
        }
        float[] table = StereoDepth.reliefTable(1600);
        assertTrue(table[0] < 0 && table[255] > 0);
        assertTrue(table[255] < StereoDepth.TITLE && StereoDepth.TITLE < StereoDepth.BUTTON);
    }

    @Test public void nearAndFarEdgesMoveInOppositeDirections() {
        int[] rgb=new int[1600], z=new int[1600], out=new int[1600];
        Arrays.fill(rgb,0xff000000);
        rgb[200]=0xff4488ff;
        Arrays.fill(rgb,500,1000,0xffaaddee);
        Arrays.fill(z,500,1000,255);
        for (int eye=0;eye<2;eye++) {
            StereoDepth.reproject(rgb,z,StereoDepth.reliefTable(1600),out,eye);
            int sign=eye==0?1:-1;
            assertEquals(0xff4488ff,out[200-sign*7]);
            assertEquals(0xffaaddee,out[500+sign*3]);
            assertEquals(0xffaaddee,out[999+sign*3]);
            assertEquals(0xff000000,out[499+sign*3]);
            assertEquals(0xff000000,out[1000+sign*3]);
            for (int sample : out) assertEquals(255,sample>>>24);
        }
    }

    @Test public void evenDiscontinuousDepthLeavesNoUnpaintedPixels() {
        Random random = new Random(17);
        int[] input = new int[1672], depth = new int[1672], output = new int[1672];
        Arrays.fill(input,0xff1098af);
        float[] table = StereoDepth.reliefTable(input.length);
        for (int row=0;row<50;row++) {
            for(int x=0;x<depth.length;x++) depth[x]=random.nextInt();
            Arrays.fill(output,0);
            StereoDepth.reproject(input,depth,table,output,row%2);
            assertArrayEquals(input,output);
        }
    }

    @Test public void historyUsesMeasuredResolutionAndLeavesOldEntriesReadable() {
        assertEquals("深海回响",Formats.title("深海回响.MKV"));
        assertEquals("第一集.终章",Formats.title("第一集.终章"));
        assertEquals("4K",Formats.badge(3840,"test.mkv"));
        assertEquals("8K",Formats.badge(8192,"test.mkv"));
        assertEquals("MP4",Formats.badge(0,"8K_sample.mp4"));
    }
}
