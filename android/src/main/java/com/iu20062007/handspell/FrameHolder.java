package com.iu20062007.handspell;

import android.util.Log;

import com.iu20062007.handspell.core.FrameSource;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Camera frame bytes shared between the Camera2 thread and the GL thread.
 *  Frames are upright + mirror-flipped (selfie space); landmarks pushed to
 *  the LandmarkStream live in the SAME space, so preview and tracking-lines
 *  agree by construction. (From spike-b, landmarks moved to LandmarkStream.)
 *
 *  v4.1: also the staged-startup bridge + diagnostics sink. The diag file
 *  lives in the app's external files dir (handspell-diag.txt) and records
 *  every startup stage + caught exception, so a startup death on a real
 *  device leaves a readable last-stage line instead of silence. */
public class FrameHolder implements FrameSource {
    public volatile byte[] rgba;
    public volatile int frameW, frameH;
    public volatile long frameSeq = 0;
    public volatile String delegate = "init";
    public volatile String status = "starting";

    /** Set by MainActivity: runs the (permission-gated) pipeline start. */
    public volatile Runnable startAction;
    /** Tracking could not be started (permission denied / init failed). */
    public volatile boolean failed = false;
    /** Camera is up and producing frames. */
    public volatile boolean cameraRunning = false;

    private File diagFile;

    public void setDiagFile(File f) { diagFile = f; }

    public void setFrame(byte[] data, int w, int h) {
        rgba = data; frameW = w; frameH = h; frameSeq++;
    }

    @Override public byte[] rgba() { return rgba; }
    @Override public int width() { return frameW; }
    @Override public int height() { return frameH; }
    @Override public long seq() { return frameSeq; }
    @Override public String statusText() { return status + " · delegate: " + delegate; }

    @Override public void requestTrackingStart() {
        Runnable r = startAction;
        if (r != null) {
            try { r.run(); } catch (Throwable t) { diag("startAction threw: " + t); }
        }
    }

    @Override public boolean trackingFailed() { return failed; }

    @Override public synchronized void diag(String line) {
        String stamp = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        String full = stamp + " " + line;
        Log.i("HandSpellDiag", full);
        File f = diagFile;
        if (f == null) return;
        FileWriter w = null;
        try {
            w = new FileWriter(f, true);
            w.write(full + "\n");
            w.flush();
        } catch (Throwable ignored) {
        } finally {
            if (w != null) { try { w.close(); } catch (Throwable ignored) {} }
        }
    }
}
