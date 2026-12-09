package com.iu20062007.handspell;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;
import com.iu20062007.handspell.core.HandSpellGame;
import com.iu20062007.handspell.core.LandmarkStream;

import java.io.File;

/**
 * v4.1 STAGED STARTUP. v4.0 started the camera + MediaPipe landmarker
 * (GPU delegate first) inside onCreate — any failure there, Java or
 * native, killed the app before the first frame (Baqer's POCO: splash →
 * black → launcher). Now:
 *
 *  Stage A — onCreate only builds the LibGDX game (menu + world). No
 *            camera, no landmarker, no permission request. The menu must
 *            always be reachable.
 *  Stage B — when the player presses «ابدأ اللعب», the core calls
 *            FrameHolder.requestTrackingStart() → startTracking() here:
 *            permission is requested if needed, then the pipeline starts
 *            on a background thread (CPU landmarker first; a one-shot GPU
 *            upgrade is attempted after CPU results flow). Every failure
 *            is caught, written to the diag file, and degrades the game
 *            to touch mode (holder.failed) instead of crashing.
 *
 * Diagnostics: every stage transition is appended to
 *   <external files dir>/handspell-diag.txt
 * and an uncaught-exception handler records Java crashes there too.
 */
public class MainActivity extends AndroidApplication {
    private static final int REQ_CAMERA = 7;
    private FrameHolder holder;
    private LandmarkStream stream;
    private HandTracker tracker;
    private CameraHelper camera;
    private volatile boolean pipelineLaunching = false;
    private volatile boolean pipelineLaunched = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        holder = new FrameHolder();
        File ext = getExternalFilesDir(null);
        if (ext != null) holder.setDiagFile(new File(ext, "handspell-diag.txt"));
        holder.diag("=== app start (v4.1 staged boot) ===");

        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try { holder.diag("UNCAUGHT on " + t.getName() + ": " + e); } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
        });

        stream = new LandmarkStream();
        holder.startAction = this::startTracking;
        HandSpellGame game = new HandSpellGame(holder, stream, new AndroidTextFactory());
        AndroidApplicationConfiguration cfg = new AndroidApplicationConfiguration();
        cfg.useAccelerometer = false;
        cfg.useCompass = false;
        cfg.useGyroscope = false;
        cfg.numSamples = 0;
        View glView = initializeForView(game, cfg);
        setContentView(glView);
        holder.diag("stage A: GL view created — menu boot only, no camera/tracker yet");
        // Stage B happens from the game (enterGame → requestTrackingStart).
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_CAMERA) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            holder.diag("permission: CAMERA granted");
            launchPipeline();
        } else {
            holder.status = "camera permission DENIED";
            holder.failed = true;
            holder.diag("permission: CAMERA DENIED — touch mode");
        }
    }

    /** Stage B entry (called from the GL thread via FrameHolder). */
    private void startTracking() {
        if (pipelineLaunched || pipelineLaunching) return;
        holder.diag("stage B: tracking start requested");
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchPipeline();
        } else {
            holder.status = "requesting camera permission";
            holder.diag("permission: requesting CAMERA");
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA));
        }
    }

    private void launchPipeline() {
        if (pipelineLaunched || pipelineLaunching) return;
        pipelineLaunching = true;
        tracker = new HandTracker(getApplicationContext(), holder, stream);
        camera = new CameraHelper(getApplicationContext(), holder, tracker);
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = tracker.init(); // CPU delegate only — cannot GL-crash
            } catch (Throwable t) {
                holder.diag("pipeline: tracker.init threw: " + t);
            }
            if (!ok) {
                holder.failed = true;
                pipelineLaunching = false;
                holder.diag("pipeline: FAILED at landmarker — touch mode");
                return;
            }
            try {
                camera.start();
            } catch (Throwable t) {
                holder.failed = true;
                pipelineLaunching = false;
                holder.diag("pipeline: camera.start threw: " + t + " — touch mode");
                return;
            }
            pipelineLaunched = true;
            pipelineLaunching = false;
            holder.diag("pipeline: up (CPU landmarker + camera)");
            scheduleGpuUpgrade();
        }, "mp-init").start();
    }

    /** After CPU results are flowing, try the GPU delegate exactly once. */
    private void scheduleGpuUpgrade() {
        new Thread(() -> {
            try {
                long deadline = System.currentTimeMillis() + 8000;
                while (System.currentTimeMillis() < deadline) {
                    if (tracker.resultsSeen >= 3) break;
                    Thread.sleep(250);
                }
                if (tracker.resultsSeen >= 3) {
                    tracker.tryUpgradeToGpu();
                } else {
                    holder.diag("tracker: GPU upgrade skipped — no CPU results within 8s");
                }
            } catch (Throwable t) {
                holder.diag("tracker: GPU upgrade thread threw: " + t);
            }
        }, "mp-gpu-upgrade").start();
    }

    @Override
    protected void onDestroy() {
        if (camera != null) camera.stop();
        if (tracker != null) tracker.close();
        super.onDestroy();
    }
}
