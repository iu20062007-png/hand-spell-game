package com.iu20062007.handspell;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;
import android.view.Surface;
import android.view.WindowManager;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Camera2 front-camera capture at 640x480 YUV. Each frame is converted to an
 * upright, mirror-flipped Bitmap (selfie space — the same space the game
 * draws), fed to the native landmarker, and published as RGBA bytes for the
 * LibGDX preview texture so preview and landmarks share ONE coordinate
 * space by construction.
 */
public class CameraHelper {
    private static final String TAG = "HandSpell";
    private final Context ctx;
    private final FrameHolder holder;
    private final HandTracker tracker;

    private HandlerThread thread;
    private Handler handler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private SurfaceTexture dummyTex;
    private Surface dummySurface;
    private int rotationDegrees = 0;
    private boolean front = true;

    public CameraHelper(Context ctx, FrameHolder holder, HandTracker tracker) {
        this.ctx = ctx; this.holder = holder; this.tracker = tracker;
    }

    @SuppressLint("MissingPermission")
    public void start() {
        thread = new HandlerThread("cam");
        thread.start();
        handler = new Handler(thread.getLooper());
        try {
            CameraManager mgr = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String camId = null;
            CameraCharacteristics chars = null;
            for (String id : mgr.getCameraIdList()) {
                CameraCharacteristics c = mgr.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) { camId = id; chars = c; break; }
            }
            if (camId == null) { camId = mgr.getCameraIdList()[0]; chars = mgr.getCameraCharacteristics(camId); front = false; }
            Integer so = chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            int sensor = so == null ? 0 : so;
            int display = displayDegrees();
            rotationDegrees = front ? (sensor + display) % 360 : (sensor - display + 360) % 360;
            Log.i(TAG, "camera " + camId + " sensor=" + sensor + " display=" + display + " rotate=" + rotationDegrees + " front=" + front);

            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size size = chooseSize(map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888));
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(this::onImage, handler);
            dummyTex = new SurfaceTexture(1);
            dummyTex.setDefaultBufferSize(size.getWidth(), size.getHeight());
            dummySurface = new Surface(dummyTex);
            mgr.openCamera(camId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    device = camera;
                    try {
                        List<Surface> targets = new ArrayList<>();
                        targets.add(reader.getSurface());
                        targets.add(dummySurface);
                        camera.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession s) {
                                session = s;
                                try {
                                    CaptureRequest.Builder b = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                                    b.addTarget(reader.getSurface());
                                    b.addTarget(dummySurface);
                                    b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                    s.setRepeatingRequest(b.build(), null, handler);
                                    holder.cameraRunning = true;
                                    holder.diag("camera: running (" + (front ? "front" : "back") + ")");
                                    holder.status = "camera running (" + (front ? "front" : "back") + ", delegate " + holder.delegate + ")";
                                } catch (Exception e) { holder.status = "capture req failed: " + e.getMessage(); }
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s) { holder.status = "session configure failed"; holder.diag("camera: session configure FAILED"); }
                        }, handler);
                    } catch (Exception e) { holder.status = "session failed: " + e.getMessage(); holder.diag("camera: session FAILED: " + e); }
                }
                @Override public void onDisconnected(CameraDevice camera) { holder.diag("camera: disconnected"); camera.close(); }
                @Override public void onError(CameraDevice camera, int error) { holder.status = "camera error " + error; holder.diag("camera: device error " + error); camera.close(); }
            }, handler);
        } catch (Exception e) {
            holder.status = "camera start failed: " + e.getMessage();
            holder.diag("camera: start FAILED: " + e);
            Log.e(TAG, "camera start failed", e);
        }
    }

    private int displayDegrees() {
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        int rot = wm.getDefaultDisplay().getRotation();
        switch (rot) {
            case Surface.ROTATION_90: return 90;
            case Surface.ROTATION_180: return 180;
            case Surface.ROTATION_270: return 270;
            default: return 0;
        }
    }

    private Size chooseSize(Size[] sizes) {
        if (sizes == null) return new Size(640, 480);
        Size best = sizes[0];
        for (Size s : sizes) {
            if (s.getWidth() == 640 && s.getHeight() == 480) return s;
            if (Math.abs(s.getWidth() - 640) < Math.abs(best.getWidth() - 640) && s.getHeight() <= s.getWidth()) best = s;
        }
        return best;
    }

    private void onImage(ImageReader r) {
        Image img = r.acquireLatestImage();
        if (img == null) return;
        try {
            Bitmap upright = yuvToUprightBitmap(img);
            if (upright != null) {
                int w = upright.getWidth(), h = upright.getHeight();
                int[] px = new int[w * h];
                upright.getPixels(px, 0, w, 0, 0, w, h);
                byte[] rgba = new byte[w * h * 4];
                for (int i = 0, n = w * h; i < n; i++) {
                    int c = px[i], o = i * 4;
                    rgba[o] = (byte) ((c >> 16) & 0xff);
                    rgba[o + 1] = (byte) ((c >> 8) & 0xff);
                    rgba[o + 2] = (byte) (c & 0xff);
                    rgba[o + 3] = (byte) 0xff;
                }
                holder.setFrame(rgba, w, h);
                tracker.detect(upright);
            }
        } catch (Exception e) {
            Log.w(TAG, "frame convert failed", e);
        } finally {
            img.close();
        }
    }

    /** YUV_420_888 -> ARGB bitmap in sensor space -> rotate (+mirror if front) to upright. */
    private Bitmap yuvToUprightBitmap(Image image) {
        int w = image.getWidth(), h = image.getHeight();
        Image.Plane yPlane = image.getPlanes()[0];
        Image.Plane uPlane = image.getPlanes()[1];
        Image.Plane vPlane = image.getPlanes()[2];
        ByteBuffer yBuf = yPlane.getBuffer(), uBuf = uPlane.getBuffer(), vBuf = vPlane.getBuffer();
        int yStride = yPlane.getRowStride(), uvStride = uPlane.getRowStride(), uvPix = uPlane.getPixelStride();
        int[] argb = new int[w * h];
        for (int j = 0; j < h; j++) {
            int yOff = j * yStride, uvOff = (j >> 1) * uvStride;
            for (int i = 0; i < w; i++) {
                int yv = yBuf.get(yOff + i) & 0xff;
                int uvIdx = uvOff + (i >> 1) * uvPix;
                int uv = (uBuf.get(uvIdx) & 0xff) - 128;
                int vv = (vBuf.get(uvIdx) & 0xff) - 128;
                int yy = Math.max(0, yv - 16);
                int r = (1192 * yy + 1634 * vv) >> 10;
                int g = (1192 * yy - 833 * vv - 400 * uv) >> 10;
                int b = (1192 * yy + 2066 * uv) >> 10;
                r = r < 0 ? 0 : (r > 255 ? 255 : r);
                g = g < 0 ? 0 : (g > 255 ? 255 : g);
                b = b < 0 ? 0 : (b > 255 ? 255 : b);
                argb[j * w + i] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        if (rotationDegrees == 0 && !front) return bmp;
        Matrix m = new Matrix();
        if (rotationDegrees != 0) m.postRotate(rotationDegrees);
        if (front) m.postScale(-1, 1); // selfie mirror — landmarks live in this same space
        Bitmap out = Bitmap.createBitmap(bmp, 0, 0, w, h, m, true);
        if (out != bmp) bmp.recycle();
        return out;
    }

    public void stop() {
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        try { if (device != null) device.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        if (thread != null) thread.quitSafely();
    }
}
