package app.bbbox.cinema;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** One decoder texture, one or two viewports. A paused frame can be reprojected without decoding. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed explicitly with a controller, never inflated from XML.
final class VideoLayer extends GLSurfaceView implements GLSurfaceView.Renderer {
    interface Listener {
        void attachVideo(VideoLayer owner, Surface surface);
        void detachVideo(VideoLayer owner);
        void rendererFailed(VideoLayer owner, String message);
    }

    private static final String VERTEX = """
        attribute vec2 point;
        varying highp vec2 p;
        void main() {
            p = point;
            gl_Position = vec4(point, 0.0, 1.0);
        }
        """;

    // p and uv use bottom-left coordinates. The decoder transform accounts for cropping and Y flip.
    private static final String FRAGMENT = """
        #extension GL_OES_EGL_image_external : require
        precision highp float;
        uniform samplerExternalOES movie;
        uniform mat4 transform;
        uniform vec2 fit;
        uniform float translation;
        uniform float sourceEye;
        uniform float panorama;
        uniform vec2 rayScale;
        uniform mat3 look;
        varying highp vec2 p;
        const float PI = 3.141592653589793;
        void main() {
            vec2 q = p - vec2(translation, 0.0);
            vec2 uv;
            if (panorama == 0.0) {
                uv = (q / fit + 1.0) * 0.5;
            } else {
                vec3 ray = normalize(look * vec3(q * rayScale, 1.0));
                float longitude = atan(ray.x, ray.z);
                float latitude = asin(clamp(ray.y, -1.0, 1.0));
                uv = vec2(0.5 + longitude / panorama, 0.5 + latitude / PI);
            }
            if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) {
                gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                return;
            }
            if (sourceEye >= 0.0) {
                uv.x = (clamp(uv.x, 0.001, 0.999) + sourceEye) * 0.5;
            }
            vec2 tc = (transform * vec4(uv, 0.0, 1.0)).xy;
            gl_FragColor = vec4(texture2D(movie, tc).rgb, 1.0);
        }
        """;

    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean pending = new AtomicBoolean();
    private final FloatBuffer quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder())
            .asFloatBuffer().put(new float[] { -1,-1, 1,-1, -1,1, 1,1 });
    private final float[] textureMatrix = new float[16], basis = new float[9];
    private volatile Projection.Frame frame;
    private volatile boolean disposed;
    private volatile SurfaceTexture texture;
    private Surface publishedSurface;
    private SurfaceTexture publishedTexture;
    private int width, height, program, textureId, aPoint, uTransform, uFit, uSourceEye,
            uTranslation, uPanorama, uScale, uLook;
    private boolean hadFrame;

    VideoLayer(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 0, 0, 0);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    void project(Projection.Frame next) {
        if (!next.equals(frame)) {
            frame = next;
            requestRender();
        }
    }

    private static int shader(int type, String source) {
        int id = GLES20.glCreateShader(type);
        GLES20.glShaderSource(id, source);
        GLES20.glCompileShader(id);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException(GLES20.glGetShaderInfoLog(id));
        return id;
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        if (disposed) return;
        hadFrame = false;
        pending.set(false);
        try {
            int v = shader(GLES20.GL_VERTEX_SHADER, VERTEX);
            int f = shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, v);
            GLES20.glAttachShader(program, f);
            GLES20.glLinkProgram(program);
            int[] result = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, result, 0);
            if (result[0] == 0) throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
            GLES20.glDeleteShader(v);
            GLES20.glDeleteShader(f);
            aPoint = GLES20.glGetAttribLocation(program, "point");
            uTransform = GLES20.glGetUniformLocation(program, "transform");
            uFit = GLES20.glGetUniformLocation(program, "fit");
            uSourceEye = GLES20.glGetUniformLocation(program, "sourceEye");
            uTranslation = GLES20.glGetUniformLocation(program, "translation");
            uPanorama = GLES20.glGetUniformLocation(program, "panorama");
            uScale = GLES20.glGetUniformLocation(program, "rayScale");
            uLook = GLES20.glGetUniformLocation(program, "look");

            GLES20.glGenTextures(1, result, 0);
            textureId = result[0];
            int target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            GLES20.glBindTexture(target, textureId);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            SurfaceTexture next = new SurfaceTexture(textureId);
            texture = next;
            next.setOnFrameAvailableListener(src -> {
                if (disposed || src != texture) return;
                pending.set(true);
                requestRender();
            }, main);
            main.post(() -> {
                if (disposed || next != texture) {
                    next.release();
                    return;
                }
                Surface old = publishedSurface;
                SurfaceTexture oldTexture = publishedTexture;
                publishedTexture = next;
                publishedSurface = new Surface(next);
                listener.attachVideo(this, publishedSurface);
                if (old != null) old.release();
                if (oldTexture != null) oldTexture.release();
            });
        } catch (RuntimeException e) {
            main.post(() -> {
                if (!disposed) listener.rendererFailed(this, e.getMessage());
            });
        }
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        width = w;
        height = h;
    }

    @Override public void onDrawFrame(GL10 gl) {
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        SurfaceTexture current = texture;
        if (current == null || disposed || width < 2 || height < 1) return;
        if (pending.getAndSet(false)) {
            try {
                current.updateTexImage();
                current.getTransformMatrix(textureMatrix);
                hadFrame = true;
            } catch (IllegalStateException e) {
                // A display may be removed during updateTexImage.
                return;
            }
        }
        Projection.Frame snapshot = frame;
        if (!hadFrame || snapshot == null) return;
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
        quad.position(0);
        GLES20.glEnableVertexAttribArray(aPoint);
        GLES20.glVertexAttribPointer(aPoint, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glUniformMatrix4fv(uTransform, 1, false, textureMatrix, 0);
        GLES20.glUniform2f(uFit, snapshot.fitX(), snapshot.fitY());
        GLES20.glUniform1f(uPanorama, (float)Math.toRadians(snapshot.mode().panorama));
        float sx = (float)Math.tan(Math.toRadians(snapshot.fov()) / 2);
        GLES20.glUniform2f(uScale, sx, sx / Projection.ASPECT);
        viewBasis(snapshot, basis);
        GLES20.glUniformMatrix3fv(uLook, 1, false, basis, 0);
        int count = snapshot.dual() ? 2 : 1;
        for (int eye = 0; eye < count; eye++) {
            int left = width * eye / count;
            GLES20.glViewport(left, 0, width * (eye + 1) / count - left, height);
            GLES20.glUniform1f(uSourceEye, snapshot.sourceEye(eye));
            GLES20.glUniform1f(uTranslation, snapshot.offset(eye) * 2);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        }
        GLES20.glDisableVertexAttribArray(aPoint);
    }

    /** Camera-to-world matrix: yaw, positive elevation, then local roll. Column major. */
    static void viewBasis(Projection.Frame frame, float[] out) {
        double a = Math.toRadians(frame.yaw()), b = Math.toRadians(frame.pitch()), c = Math.toRadians(frame.roll());
        float ca = (float)Math.cos(a), sa = (float)Math.sin(a), cb = (float)Math.cos(b), sb = (float)Math.sin(b);
        float cr = (float)Math.cos(c), sr = (float)Math.sin(c);
        out[0] = ca * cr - sa * sb * sr;
        out[1] = cb * sr;
        out[2] = -sa * cr - ca * sb * sr;
        out[3] = -ca * sr - sa * sb * cr;
        out[4] = cb * cr;
        out[5] = sa * sr - ca * sb * cr;
        out[6] = sa * cb;
        out[7] = sb;
        out[8] = ca * cb;
    }

    /** Called on the UI thread before the stage is removed. */
    void dispose() {
        if (disposed) return;
        disposed = true;
        listener.detachVideo(this);
        onPause();
        if (publishedSurface != null) publishedSurface.release();
        if (publishedTexture != null) publishedTexture.release();
        texture = null;
        publishedSurface = null;
        publishedTexture = null;
    }
}
