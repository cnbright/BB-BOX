package app.bbbox.cinema;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * GT standard IMU report decoder and relative orientation estimator. Units in the stream are
 * m/s², degrees/s, and unsigned 100 µs ticks. Packet layout / mounting references are in docs.
 * All fusion math is independent of Android, so captured and synthetic motion can be tested.
 */
final class GtMotion {
    static final int SENSOR = 0x65, RESPONSE = 0xc8, STANDARD = 0x40;
    static final int INFO = 0, START = 1, STOP = 2;
    static final int MAX_PACKET = 64;
    private static final double RAD = Math.PI / 180.0;
    private static final double MOUNT = -25 * RAD;
    private static final double COS = Math.cos(MOUNT), SIN = Math.sin(MOUNT);

    record Sample(long tick, double ax, double ay, double az, double gx, double gy, double gz) {}
    record Pose(float yaw, float pitch, float roll) {
        static final Pose CENTER = new Pose(0,0,0);
    }

    /** Only identity and IMU commands are supported. No display, calibration or firmware writes. */
    static byte[] command(int code) {
        if (code < INFO || code > STOP) throw new IllegalArgumentException();
        byte[] request = new byte[MAX_PACKET];
        request[0] = 0x66;
        request[1] = (byte)code;
        return request;
    }

    static boolean valid(byte[] report, int type, int length) {
        return report != null && report.length >= length && report.length <= MAX_PACKET
                && (report[0]&255)==0x99 && (report[1]&255)==type && (report[2]&255)==report.length;
    }

    static boolean reply(byte[] report, int code) {
        return valid(report,RESPONSE,9) && (report[8]&255)==code;
    }

    static boolean standardBoard(byte[] report) {
        return reply(report,INFO) && report.length >= 44 && (report[21]&255)==STANDARD;
    }

    static Sample decode(byte[] packet) {
        if (!valid(packet,SENSOR,44)) return null;
        ByteBuffer data=ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN);
        double ax=data.getFloat(4), ay=data.getFloat(8), az=data.getFloat(12);
        double gx=data.getFloat(16), gy=data.getFloat(20), gz=data.getFloat(24);
        double a2=ax*ax+ay*ay+az*az, g2=gx*gx+gy*gy+gz*gz;
        if (!Double.isFinite(a2+g2) || a2>100*100 || g2>1600*1600) return null;
        long tick=Integer.toUnsignedLong(data.getInt(40));
        return new Sample(tick,ax,ay*COS-az*SIN,ay*SIN+az*COS,gx,gy*COS-gz*SIN,gy*SIN+gz*COS);
    }

    /** Assemble arbitrary USB chunks while discarding padding and malformed headers. */
    static final class Framer {
        private final byte[] bytes = new byte[MAX_PACKET];
        private int n;
        byte[] accept(byte b) {
            int v=b&255;
            if (n==0 && v!=0x99) return null;
            if ((n==1 && v!=SENSOR && v!=RESPONSE) || (n==2 && (v<4 || v>MAX_PACKET))) {
                n = v==0x99 ? 1 : 0;
                return null;
            }
            bytes[n++]=b;
            if (n>3 && n==(bytes[2]&255)) {
                byte[] packet=java.util.Arrays.copyOf(bytes,n);
                n=0;
                return packet;
            }
            return null;
        }
    }

    private long previousTick=-1;
    private int quietCount;
    private double quietDuration;
    private double bx, by, bz, ux, uy, uz;
    private boolean calibrated;
    // Unit quaternions map local right/up/back axes into the initial head frame.
    private double w=1, x, y, z;
    private double nw=1, nx, ny, nz;

    boolean ready() { return calibrated; }

    void recenter() {
        nw=w; nx=-x; ny=-y; nz=-z;
    }

    private void resetQuietWindow() {
        quietCount=0;
        quietDuration=0;
        bx=by=bz=ux=uy=uz=0;
    }

    /** Require a short stationary window instead of treating deliberate turns as gyro bias. */
    boolean feed(Sample s) {
        if (s == null) return false;
        long ticks = previousTick < 0 ? 0 : (s.tick-previousTick)&0xffffffffL;
        previousTick=s.tick;
        double dt = ticks*.0001;
        if (dt <= 0 || dt>.125) {
            if (!calibrated && dt>.125) resetQuietWindow();
            return false;
        }
        double norm = Math.sqrt(s.ax*s.ax+s.ay*s.ay+s.az*s.az);
        if (!calibrated) {
            if (norm<8.9 || norm>10.8 || s.gx*s.gx+s.gy*s.gy+s.gz*s.gz>9) {
                resetQuietWindow();
                return false;
            }
            quietCount++;
            quietDuration+=dt;
            bx+=s.gx; by+=s.gy; bz+=s.gz;
            ux+=s.ax; uy+=s.ay; uz+=s.az;
            if (quietCount>=50 && quietDuration>=1.6) {
                double len=Math.sqrt(ux*ux+uy*uy+uz*uz);
                if (len < 8*quietCount) { resetQuietWindow(); return false; }
                bx/=quietCount; by/=quietCount; bz/=quietCount;
                ux/=len; uy/=len; uz/=len;
                calibrated=true;
            }
            return calibrated;
        }

        double rx=(s.gx-bx)*RAD, ry=(s.gy-by)*RAD, rz=(s.gz-bz)*RAD;
        // Accelerometer fixes slow tilt drift. Ignore it under appreciable linear acceleration.
        double trust = 1-Math.abs(norm-9.81)/1.2;
        if (trust>0) {
            double px=(1-2*(y*y+z*z))*ux+2*(x*y+w*z)*uy+2*(x*z-w*y)*uz;
            double py=2*(x*y-w*z)*ux+(1-2*(x*x+z*z))*uy+2*(y*z+w*x)*uz;
            double pz=2*(x*z+w*y)*ux+2*(y*z-w*x)*uy+(1-2*(x*x+y*y))*uz;
            double gain=.85*trust/norm;
            rx+=gain*(s.ay*pz-s.az*py);
            ry+=gain*(s.az*px-s.ax*pz);
            rz+=gain*(s.ax*py-s.ay*px);
        }
        double speed=Math.sqrt(rx*rx+ry*ry+rz*rz);
        double k=speed<1e-8 ? dt*.5 : Math.sin(speed*dt*.5)/speed;
        double t=Math.cos(speed*dt*.5);
        double a=w*t-k*(x*rx+y*ry+z*rz);
        double b=x*t+k*(w*rx+y*rz-z*ry);
        double c=y*t+k*(w*ry+z*rx-x*rz);
        double d=z*t+k*(w*rz+x*ry-y*rx);
        double mag=Math.sqrt(a*a+b*b+c*c+d*d);
        w=a/mag; x=b/mag; y=c/mag; z=d/mag;
        return true;
    }

    Pose pose() {
        double a=nw*w-nx*x-ny*y-nz*z;
        double b=nw*x+nx*w+ny*z-nz*y;
        double c=nw*y+ny*w+nz*x-nx*z;
        double d=nw*z+nz*w+nx*y-ny*x;
        // Looking down the physical -Z axis corresponds to the projection's +Z.
        double yaw=Math.atan2(-2*(b*d+a*c),1-2*(b*b+c*c));
        double pitch=Math.asin(Math.max(-1,Math.min(1,2*(a*b-c*d))));
        double roll=Math.atan2(2*(b*c+a*d),1-2*(b*b+d*d));
        return new Pose((float)(yaw/RAD),(float)(pitch/RAD),(float)(roll/RAD));
    }
}
