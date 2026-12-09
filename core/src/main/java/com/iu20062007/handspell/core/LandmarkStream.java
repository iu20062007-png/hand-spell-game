package com.iu20062007.handspell.core;

/**
 * Timestamped ring buffer of hand-landmark samples — the native port of the
 * web v3 stream. The Android tracker pushes every detection (up to 2 hands,
 * each with its MediaPipe handedness label); the STRICT hand-side filter is
 * applied at ingest: only the selected side is stored, the other hand is
 * ignored entirely. The render loop samples at (now − interpDelay) with
 * interpolation + capped extrapolation, so rendering runs at engine rate
 * regardless of inference rate.
 */
public class LandmarkStream {
    public static class Sample {
        public long t;                 // ms, SystemClock.uptimeMillis clock
        public final float[] pts = new float[63]; // 21 × (x,y,z), image space
    }

    private final Sample[] buf = new Sample[12];
    private int size = 0;
    private long lastPushT = 0;
    private float pushIntervalMs = 50f;
    /** Raw latest accepted sample (for the tracking-lines overlay). */
    public volatile Sample rawLatest = null;
    /** Which side to accept: true = Right, false = Left. Set from settings. */
    public volatile boolean wantRight = true;

    public LandmarkStream() {
        for (int i = 0; i < buf.length; i++) buf[i] = new Sample();
    }

    /** hands: [n][21][3] normalized landmarks; handed: MediaPipe labels ("Left"/"Right"). */
    public synchronized void push(long tMs, float[][][] hands, String[] handed) {
        if (hands == null || hands.length == 0) return;
        int pick = -1;
        String want = wantRight ? "Right" : "Left";
        for (int i = 0; i < hands.length; i++) {
            if (handed != null && i < handed.length && handed[i] != null) {
                if (handed[i].equalsIgnoreCase(want)) { pick = i; break; }
            }
        }
        if (pick < 0) {
            // No labels at all: accept hand 0 (single-hand fallback).
            if (handed == null || handed.length == 0 || handed[0] == null) pick = 0;
            else return; // labels exist but none matches the selected side: strict reject
        }
        float[][] h = hands[pick];
        if (h == null || h.length < 21) return;
        Sample s;
        if (size < buf.length) { s = buf[size++]; }
        else {
            s = buf[0];
            System.arraycopy(buf, 1, buf, 0, buf.length - 1);
            buf[buf.length - 1] = s;
        }
        s.t = tMs;
        for (int i = 0; i < 21; i++) {
            s.pts[i * 3] = h[i][0];
            s.pts[i * 3 + 1] = h[i][1];
            s.pts[i * 3 + 2] = h[i].length > 2 ? h[i][2] : 0f;
        }
        if (lastPushT > 0) {
            long iv = tMs - lastPushT;
            if (iv > 4) pushIntervalMs = clamp(pushIntervalMs * 0.7f + iv * 0.3f, 16, 2000);
        }
        lastPushT = tMs;
        rawLatest = s;
    }

    public synchronized void clear() { size = 0; rawLatest = null; }

    public float interpDelayMs() { return clamp(pushIntervalMs * 1.15f, 30, 120); }
    public float pushIntervalMs() { return pushIntervalMs; }

    /** Sample at targetT into out[21][3]. Returns false when the buffer is empty. */
    public synchronized boolean sample(long targetT, float[][] out) {
        if (size == 0) return false;
        Sample first = buf[0], last = buf[size - 1];
        if (size == 1 || targetT <= first.t) { write(first, first, 0, out); return true; }
        if (targetT >= last.t) {
            Sample prev = buf[size - 2];
            long span = Math.max(1, last.t - prev.t);
            float f = 1f + Math.min(targetT - last.t, 45) / (float) span;
            write(prev, last, f, out);
            return true;
        }
        for (int i = 0; i < size - 1; i++) {
            Sample a = buf[i], b = buf[i + 1];
            if (targetT >= a.t && targetT <= b.t) {
                write(a, b, (targetT - a.t) / (float) Math.max(1, b.t - a.t), out);
                return true;
            }
        }
        write(last, last, 0, out);
        return true;
    }

    private static void write(Sample a, Sample b, float f, float[][] out) {
        for (int i = 0; i < 21; i++) {
            out[i][0] = a.pts[i * 3] + (b.pts[i * 3] - a.pts[i * 3]) * f;
            out[i][1] = a.pts[i * 3 + 1] + (b.pts[i * 3 + 1] - a.pts[i * 3 + 1]) * f;
            out[i][2] = a.pts[i * 3 + 2] + (b.pts[i * 3 + 2] - a.pts[i * 3 + 2]) * f;
        }
    }

    static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }
}
