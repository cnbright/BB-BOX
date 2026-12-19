package app.bbbox.cinema;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class GtMotionTest {
    private final GtMotion fusion=new GtMotion();

    private static byte[] packet(int type) {
        byte[] bytes=new byte[64];
        bytes[0]=(byte)0x99; bytes[1]=(byte)type; bytes[2]=64;
        return bytes;
    }

    @Test public void onlyConfirmedModelMayStartTracking() {
        byte[] r=packet(GtMotion.RESPONSE);
        r[21]=0x41;
        assertFalse(GtMotion.standardBoard(r));
        r[21]=0x40;
        assertTrue(GtMotion.standardBoard(r));
        r[8]=8;
        assertFalse(GtMotion.standardBoard(r));
        assertFalse(GtMotion.reply(r,GtMotion.START));
        assertThrows(IllegalArgumentException.class,() -> GtMotion.command(6));
        assertEquals(64,GtMotion.command(GtMotion.START).length);
        assertEquals(0x66,GtMotion.command(GtMotion.INFO)[0]);
    }

    @Test public void invalidAndTruncatedReportsAreIgnored() {
        assertNull(GtMotion.decode(null));
        assertNull(GtMotion.decode(new byte[21]));
        byte[] p=packet(GtMotion.SENSOR);
        ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).putFloat(20,Float.NaN);
        assertNull(GtMotion.decode(p));
        p[2]=32;
        assertNull(GtMotion.decode(p));
    }

    @Test public void framesAreReassembledAndTiltIsCorrected() {
        byte[] m=packet(GtMotion.SENSOR);
        ByteBuffer buf=ByteBuffer.wrap(m).order(ByteOrder.LITTLE_ENDIAN);
        buf.putFloat(8,8.89f).putFloat(12,4.14f);
        buf.putFloat(20,9.0631f).putFloat(24,4.2262f).putInt(40,0xffffffed);
        GtMotion.Framer f=new GtMotion.Framer();
        List<byte[]> result=new ArrayList<>();
        for(byte[] chunk:new byte[][]{new byte[]{1,2,3,(byte)0x99,0x65,88},m,new byte[18],packet(GtMotion.RESPONSE)})
            for(byte b:chunk) { byte[] got=f.accept(b); if(got!=null) result.add(got); }
        assertEquals(2,result.size());
        GtMotion.Sample out=GtMotion.decode(result.get(0));
        assertNotNull(out);
        assertEquals(0xffffffedL,out.tick());
        assertEquals(9.81,out.ay(),.02);
        assertEquals(0,out.az(),.02);
        assertEquals(10,out.gy(),.001);
        assertEquals(0,out.gz(),.001);
    }

    private long tick=0xffffff00L;
    private void feed(double gx,double gy,double gz,int count) {
        for(int i=0; i<count; i++) {
            tick=(tick+100)&0xffffffffL;
            fusion.feed(new GtMotion.Sample(tick,0,9.81,0,gx+.2,gy-.3,gz+.15));
        }
    }

    @Test public void stillnessBiasTickWrapLeftTurnAndRecenter() {
        feed(0,0,0,220);
        assertTrue(fusion.ready());
        feed(0,90,0,100);
        assertEquals(-90,fusion.pose().yaw(),.05);
        assertEquals(0,fusion.pose().pitch(),.05);
        assertEquals(0,fusion.pose().roll(),.05);
        fusion.recenter();
        feed(0,0,0,500);
        assertEquals(0,fusion.pose().yaw(),.05);
        feed(0,-35,0,100);
        assertEquals(35,fusion.pose().yaw(),.05);
    }

    @Test public void movementsResetCalibrationAndLongGapsAreIgnored() {
        feed(0,0,0,140);
        feed(0,12,0,12);
        feed(0,0,0,100);
        assertFalse(fusion.ready());
        feed(0,0,0,100);
        assertTrue(fusion.ready());
        tick+=4000;
        feed(0,100,0,1);
        assertEquals(0,fusion.pose().yaw(),.01);
    }

    @Test public void upwardsLookAndReturnAreStable() {
        feed(0,0,0,200);
        for(int i=1;i<=100;i++) {
            double a=Math.toRadians(30*i/100.0);
            tick+=100;
            fusion.feed(new GtMotion.Sample(tick,0,9.81*Math.cos(a),-9.81*Math.sin(a),30.2,-.3,.15));
        }
        assertEquals(30,fusion.pose().pitch(),.4);
        feed(0,0,0,800);
        assertEquals(0,fusion.pose().pitch(),.1);
    }
}
