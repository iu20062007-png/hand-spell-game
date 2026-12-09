package com.iu20062007.handspell;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;
import com.iu20062007.handspell.core.LandmarkStream;

import java.util.List;

/**
 * Native MediaPipe Hand Landmarker (tasks-vision 0.10.29) in LIVE_STREAM
 * mode. Pushes up to 2 hands (xyz + handedness label) into the game's
 * LandmarkStream, which applies the strict hand-side filter.
 *
 * v4.1 hardening: v4.0 created the landmarker with the GPU delegate FIRST
 * during app startup — a native crash inside GPU-delegate creation on an
 * untested GPU/driver kills the whole process before the first frame and
 * cannot be caught from Java. Now init() is CPU-only (the delegate that
 * cannot crash the process at the GL level); the GPU delegate is attempted
 * later, once, via tryUpgradeToGpu() after CPU results are already
 * flowing, and any Java-level failure simply keeps the CPU landmarker.
 */
public class HandTracker {
    private static final String TAG = "HandSpell";
    private final Context ctx;
    private final FrameHolder holder;
    private final LandmarkStream stream;
    private volatile HandLandmarker landmarker;
    private volatile long lastTimestamp = 0;
    /** Number of result callbacks received (proves the pipeline is live). */
    public volatile long resultsSeen = 0;

    public HandTracker(Context ctx, FrameHolder holder, LandmarkStream stream) {
        this.ctx = ctx;
        this.holder = holder;
        this.stream = stream;
    }

    /** CPU delegate only — called on a background thread from Stage B. */
    public boolean init() {
        holder.diag("tracker: creating landmarker (CPU delegate)");
        try {
            landmarker = build(Delegate.CPU);
            holder.delegate = "CPU";
            holder.status = "landmarker ready (CPU)";
            holder.diag("tracker: landmarker ready (CPU)");
            Log.i(TAG, "HandLandmarker created with CPU delegate");
            return true;
        } catch (Throwable t) {
            holder.status = "landmarker FAILED: " + t;
            holder.diag("tracker: landmarker creation FAILED: " + t);
            Log.e(TAG, "HandLandmarker creation failed", t);
            return false;
        }
    }

    /**
     * One-shot GPU upgrade, attempted only after CPU results are flowing.
     * Builds a second landmarker with the GPU delegate; on success swaps it
     * in and closes the CPU one. Any Throwable keeps the CPU landmarker.
     */
    public boolean tryUpgradeToGpu() {
        holder.diag("tracker: GPU upgrade attempt (CPU results=" + resultsSeen + ")");
        HandLandmarker gpu = null;
        try {
            gpu = build(Delegate.GPU);
        } catch (Throwable t) {
            holder.diag("tracker: GPU delegate creation failed, staying on CPU: " + t);
            Log.w(TAG, "GPU delegate creation failed, staying on CPU", t);
            return false;
        }
        HandLandmarker old = landmarker;
        landmarker = gpu;
        holder.delegate = "GPU";
        holder.status = "landmarker ready (GPU)";
        holder.diag("tracker: GPU delegate active");
        Log.i(TAG, "HandLandmarker upgraded to GPU delegate");
        if (old != null && old != gpu) { try { old.close(); } catch (Throwable ignored) {} }
        return true;
    }

    private HandLandmarker build(Delegate delegate) {
        BaseOptions base = BaseOptions.builder()
                .setModelAssetPath("hand_landmarker.task")
                .setDelegate(delegate)
                .build();
        HandLandmarker.HandLandmarkerOptions options =
                HandLandmarker.HandLandmarkerOptions.builder()
                        .setBaseOptions(base)
                        .setRunningMode(RunningMode.LIVE_STREAM)
                        .setNumHands(2)
                        .setMinHandDetectionConfidence(0.5f)
                        .setMinHandPresenceConfidence(0.5f)
                        .setMinTrackingConfidence(0.5f)
                        .setResultListener(this::onResult)
                        .setErrorListener(e -> {
                            holder.status = "landmarker error: " + e.getMessage();
                            holder.diag("tracker: landmarker error: " + e.getMessage());
                            Log.e(TAG, "landmarker error", e);
                        })
                        .build();
        return HandLandmarker.createFromOptions(ctx, options);
    }

    private void onResult(HandLandmarkerResult result, MPImage input) {
        resultsSeen++;
        List<List<NormalizedLandmark>> all = result.landmarks();
        if (all == null || all.isEmpty()) return;
        int n = Math.min(2, all.size());
        float[][][] hands = new float[n][21][3];
        String[] handed = new String[n];
        List<List<Category>> handedness = result.handedness();
        for (int i = 0; i < n; i++) {
            List<NormalizedLandmark> lms = all.get(i);
            if (lms == null || lms.size() < 21) continue;
            for (int j = 0; j < 21; j++) {
                NormalizedLandmark lm = lms.get(j);
                hands[i][j][0] = lm.x();
                hands[i][j][1] = lm.y();
                hands[i][j][2] = lm.z();
            }
            if (handedness != null && i < handedness.size() && handedness.get(i) != null
                    && !handedness.get(i).isEmpty()) {
                handed[i] = handedness.get(i).get(0).categoryName();
            }
        }
        // nanoTime clock: the core game reads the same clock on any platform.
        stream.push(System.nanoTime() / 1000000L, hands, handed);
    }

    /** Feed one upright bitmap frame. Non-blocking (LIVE_STREAM async). */
    public void detect(Bitmap bitmap) {
        HandLandmarker lm = landmarker;
        if (lm == null || bitmap == null) return;
        long ts = SystemClock.uptimeMillis();
        if (ts <= lastTimestamp) ts = lastTimestamp + 1;
        lastTimestamp = ts;
        MPImage img = new BitmapImageBuilder(bitmap).build();
        try {
            lm.detectAsync(img, ts);
        } catch (Throwable t) {
            holder.status = "detectAsync error: " + t.getMessage();
        }
    }

    public void close() {
        HandLandmarker lm = landmarker;
        landmarker = null;
        if (lm != null) { try { lm.close(); } catch (Throwable ignored) {} }
    }
}
