package app.bbbox.cinema;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.Choreographer;
import android.widget.Toast;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Optional GT standard motion source. Never opened automatically, even on a known device. */
final class GtTracking {
    private static final int VID=0x3941, PID=0xaf50;
    private record Port(UsbInterface iface, UsbEndpoint input, UsbEndpoint output) {}

    private final MainActivity app;
    private final UsbManager manager;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Choreographer frames=Choreographer.getInstance();
    private BroadcastReceiver receiver;
    private volatile int version;
    private volatile int recenterRevision;
    private volatile GtMotion.Pose newest;
    private boolean enabled, tracking;
    private String state="未开启";

    GtTracking(MainActivity app) {
        this.app=app;
        manager=(UsbManager)app.getSystemService(Context.USB_SERVICE);
    }

    String state() { return state; }
    boolean enabled() { return enabled; }
    boolean tracking() { return tracking; }

    private UsbDevice headset() {
        if (manager == null) return null;
        for (UsbDevice device : manager.getDeviceList().values())
            if (device.getVendorId()==VID && device.getProductId()==PID) return device;
        return null;
    }

    private Port port(UsbDevice device) {
        Port other=null;
        int count=0;
        for (int i=0;i<device.getInterfaceCount();i++) {
            UsbInterface iface=device.getInterface(i);
            if (iface.getInterfaceClass()!=UsbConstants.USB_CLASS_HID &&
                    iface.getInterfaceClass()!=UsbConstants.USB_CLASS_VENDOR_SPEC) continue;
            UsbEndpoint in=null,out=null;
            for(int j=0;j<iface.getEndpointCount();j++) {
                UsbEndpoint ep=iface.getEndpoint(j);
                if (ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_INT && ep.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK)
                    continue;
                if (ep.getMaxPacketSize()<GtMotion.MAX_PACKET) continue;
                if (ep.getDirection()==UsbConstants.USB_DIR_IN) in=ep;
                else out=ep;
            }
            if (in!=null && out!=null) {
                Port candidate=new Port(iface,in,out);
                if (iface.getId()==5) return candidate;
                count++;
                other=candidate;
            }
        }
        return count==1 ? other : null;
    }

    void start() {
        if (enabled) return;
        if (!app.inMovie() || !app.projection.mode.spherical()) {
            problem("请先播放 180° 或 360° 视频");
            return;
        }
        if (!app.route.external()) {
            problem("请先连接雷鸟 GT 外屏");
            return;
        }
        UsbDevice device=headset();
        if (device==null || port(device)==null) {
            problem("没有识别到 GT 传感器，仍可滑动环视");
            return;
        }
        enabled=true;
        int token=++version;
        if (manager.hasPermission(device)) { begin(device,token); return; }
        state="正在等待 USB 授权";
        String action=app.getPackageName()+".GT_REQUEST_"+token;
        receiver=new BroadcastReceiver() {
            @Override public void onReceive(Context context,Intent result) {
                if (token!=version || !action.equals(result.getAction())) return;
                unregister();
                // Re-check the active device and actual permission, not mutable intent extras.
                UsbDevice current=headset();
                if (current!=null && current.getDeviceId()==device.getDeviceId() && manager.hasPermission(current))
                    begin(current,token);
                else problem("未获得 GT 的 USB 授权，仍可滑动环视");
            }
        };
        try {
            IntentFilter filter=new IntentFilter(action);
            if (Build.VERSION.SDK_INT>=33) app.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(receiver,filter);
            PendingIntent grant=PendingIntent.getBroadcast(app,token,new Intent(action).setPackage(app.getPackageName()),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT);
            manager.requestPermission(device,grant);
        } catch (RuntimeException e) { problem("无法请求 USB 权限，请重新连接眼镜"); }
    }

    private void unregister() {
        if (receiver!=null) {
            try { app.unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) { }
            receiver=null;
        }
    }

    private void problem(String text) {
        stop();
        state=text;
        app.notifyUser(text);
        Toast.makeText(app,text,Toast.LENGTH_LONG).show();
    }

    private void begin(UsbDevice device,int token) {
        state="正在连接，请保持头部静止";
        app.notifyUser(state);
        worker.execute(() -> {
            try {
                stream(device,token);
            } catch (IOException | RuntimeException e) {
                String error = e instanceof IOException ? e.getMessage() : "GT 传感器连接中断";
                app.deliver(() -> { if (version==token) problem(error); });
            }
        });
    }

    private final Choreographer.FrameCallback follow = new Choreographer.FrameCallback() {
        @Override public void doFrame(long time) {
            if (!tracking) return;
            GtMotion.Pose pose = newest;
            if (pose!=null && pose!=app.projection.head) {
                app.projection.head=pose;
                if (app.route.stage!=null) app.route.stage.updateProjection();
            }
            frames.postFrameCallback(this);
        }
    };

    private void stream(UsbDevice device,int token) throws IOException {
        if (version!=token) return;
        Port endpoints=port(device);
        if (endpoints==null) throw new IOException("GT 接口不可用");
        UsbDeviceConnection channel=manager.openDevice(device);
        if (channel==null) throw new IOException("无法访问 GT，请关闭其他占用眼镜的应用");
        boolean claimed=false, started=false;
        try {
            claimed=channel.claimInterface(endpoints.iface(),true);
            if (!claimed) throw new IOException("GT 接口忙，请退出其他眼镜应用");
            Reader reader=new Reader(channel,endpoints,token);
            byte[] info=reader.request(GtMotion.INFO);
            if (!GtMotion.standardBoard(info)) throw new IOException("没有确认 GT 标准版传感器型号");
            if (version!=token) return;
            started=true;
            if (reader.request(GtMotion.START)==null) throw new IOException("GT 没有确认开启传感器");
            GtMotion fusion=new GtMotion();
            int revision=recenterRevision;
            boolean announced=false;
            long start=SystemClock.elapsedRealtime(), last=start;
            while (version==token) {
                byte[] frame=reader.read(100);
                long now=SystemClock.elapsedRealtime();
                if (now-last>1700) throw new IOException("GT 姿态数据中断，已恢复触控环视");
                if (!announced && now-start>13000)
                    throw new IOException("校准超时，请保持头部静止后重试");
                GtMotion.Sample sample=GtMotion.decode(frame);
                if (sample==null) continue;
                last=now;
                if (!fusion.feed(sample)) continue;
                if (revision!=recenterRevision) {
                    revision=recenterRevision;
                    fusion.recenter();
                }
                if (token!=version) break;
                newest=fusion.pose();
                if (!announced) {
                    announced=true;
                    app.deliver(() -> {
                        if (token!=version) return;
                        state="正在跟随头部";
                        tracking=true;
                        app.projection.recenter();
                        frames.postFrameCallback(follow);
                        app.notifyUser("GT 头控已开启，点准星可回正");
                    });
                }
            }
        } finally {
            if (started) {
                try { channel.bulkTransfer(endpoints.output(),GtMotion.command(GtMotion.STOP),GtMotion.MAX_PACKET,180); }
                catch (RuntimeException ignored) { }
            }
            if (claimed) {
                try { channel.releaseInterface(endpoints.iface()); } catch (RuntimeException ignored) { }
            }
            channel.close();
        }
    }

    private final class Reader {
        final GtMotion.Framer framer=new GtMotion.Framer();
        final Port port;
        final UsbDeviceConnection channel;
        final int token;
        final byte[] chunk;
        int offset,size;
        Reader(UsbDeviceConnection channel, Port port, int token) {
            this.channel=channel;
            this.port=port;
            this.token=token;
            chunk=new byte[port.input().getMaxPacketSize()];
        }
        byte[] request(int code) throws IOException {
            if (token!=version) return null;
            byte[] packet=GtMotion.command(code);
            if (channel.bulkTransfer(port.output(),packet,packet.length,300)!=packet.length)
                throw new IOException("GT 接口未响应，请重新连接");
            long until=SystemClock.elapsedRealtime()+1400;
            while (token==version && SystemClock.elapsedRealtime()<until) {
                byte[] result=read(100);
                if (GtMotion.reply(result,code)) return result;
            }
            return null;
        }

        byte[] read(int timeout) {
            long until=SystemClock.elapsedRealtime()+timeout;
            while (token==version && SystemClock.elapsedRealtime()<until) {
                if (offset>=size) {
                    offset=0;
                    size=channel.bulkTransfer(port.input(),chunk,chunk.length,65);
                    if (size<=0) { SystemClock.sleep(5); continue; }
                }
                byte[] out=framer.accept(chunk[offset++]);
                if (out!=null) return out;
            }
            return null;
        }
    }

    void recenter() {
        recenterRevision++;
        newest=GtMotion.Pose.CENTER;
        app.projection.head=GtMotion.Pose.CENTER;
    }

    void stop() {
        version++;
        unregister();
        enabled=false;
        tracking=false;
        frames.removeFrameCallback(follow);
        state="未开启";
        recenter();
    }

    void destroy() {
        stop();
        worker.shutdownNow();
    }
}
