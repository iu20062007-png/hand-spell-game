package com.iu20062007.handspell.core;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;

/**
 * In-game hand math — port of the web v3 applyLandmarks / handFeatures /
 * palmNormalWorld. Landmarks arrive in MediaPipe image space (x right,
 * y down, z away from camera); the world transform is a proper rotation
 * (det +1) into the player's view basis with wrist-relative depth, so a
 * palm facing the camera shows the BACK of the in-game hand and vice
 * versa (the v3 palm-facing fix).
 *
 * INPUT CONTRACT (v4.4): the landmarks handed to applyLandmarks are in
 * SELFIE space — the Android pipeline mirrors the front-camera frames
 * before MediaPipe (CameraHelper postScale(-1, 1)) so the PiP preview
 * reads like a mirror. Web v3 fed MediaPipe the RAW stream (its mirror
 * was CSS preview-only), and the transform below was written for raw
 * input: it already carries a mirror compensation ((0.5−wx), −dx).
 * applyLandmarks therefore un-mirrors x (1−x) into raw image space
 * before running the v3 transform; without that step the compensation
 * applies twice and the in-game hand comes out mirrored.
 */
public class HandMath {
    public static final int[][] BONES = {
        {0,1},{1,2},{2,3},{3,4},{0,5},{5,6},{6,7},{7,8},{5,9},{9,10},{10,11},{11,12},
        {9,13},{13,14},{14,15},{15,16},{13,17},{17,18},{18,19},{19,20},{0,17}
    };
    public static final float[] JOINT_R = {1.5f,1.15f,1.05f,0.95f,0.85f,1.2f,1.05f,0.95f,0.82f,1.25f,1.08f,0.95f,0.82f,1.18f,1.02f,0.9f,0.8f,1.1f,0.95f,0.85f,0.75f};
    public static final float[] BONE_R = {1.3f,1.15f,1.0f,0.9f,1.35f,1.1f,0.95f,0.85f,1.4f,1.12f,0.98f,0.86f,1.25f,1.05f,0.92f,0.82f,1.05f,0.9f,0.8f,0.72f,1.2f};

    public final Vector3[] world = new Vector3[21];
    public final Vector3 anchor = new Vector3(0, 1.6f, 6.5f);
    /** Scratch: the incoming sample un-mirrored into raw image space. */
    private final float[][] nrm = new float[21][3];
    private final Vector3 prevAnchor = new Vector3();
    private final Vector3 target = new Vector3();
    public boolean present = false;
    public long lastSeenMs = 0;
    public float size = 0.2f;
    public float roll = 0;

    public HandMath() { for (int i = 0; i < 21; i++) world[i] = new Vector3(); }

    /** View basis for yaw/pitch (YXZ), written into the three out vectors. */
    public static void viewBasis(float yaw, float pitch, Vector3 right, Vector3 up, Vector3 fwd) {
        float cy = MathUtils.cos(yaw), sy = MathUtils.sin(yaw);
        float cp = MathUtils.cos(pitch), sp = MathUtils.sin(pitch);
        right.set(cy, 0, -sy);
        up.set(sp * sy, cp, sp * cy);
        fwd.set(-cp * sy, sp, -cp * cy);
    }

    public void applyLandmarks(float[][] lm, float dtReal, Vector3 playerPos,
                               Vector3 basisRight, Vector3 basisUp, Vector3 basisFwd,
                               float sensitivity, long nowMs) {
        // v4.4 mirror fix: lm is in SELFIE space (the Android pipeline
        // mirrors frames before MediaPipe); the transform below is the
        // web-v3 transform written for RAW image space and already
        // contains the mirror compensation. Un-mirror x into raw space
        // first, then run the v3 math unchanged (anchor, joints AND roll
        // all stay v3-consistent). The caller's feature extraction runs
        // on the original sample and is distance/y based, hence
        // mirror-invariant; the stream's rawLatest stays in selfie space
        // so the PiP tracking-lines overlay still matches the preview.
        for (int i = 0; i < 21; i++) {
            nrm[i][0] = 1f - lm[i][0];
            nrm[i][1] = lm[i][1];
            nrm[i][2] = lm[i].length > 2 ? lm[i][2] : 0f;
        }
        lm = nrm;
        float wx = lm[0][0], wy = lm[0][1], wz = lm[0][2];
        float m9x = lm[9][0], m9y = lm[9][1];
        size = (float) Math.hypot(m9x - wx, m9y - wy);
        if (size == 0) size = 0.2f;
        float nx = (0.5f - wx) * 2f;
        float ny = (0.5f - wy) * 2f;
        float depth = clamp(3.4f - size * 3.2f, 2.2f, 4.4f);
        target.set(playerPos)
            .add(basisRight.x * nx * 2.6f * sensitivity, basisRight.y * nx * 2.6f * sensitivity, basisRight.z * nx * 2.6f * sensitivity)
            .add(basisUp.x * (ny * 1.7f * sensitivity - 0.55f), basisUp.y * (ny * 1.7f * sensitivity - 0.55f), basisUp.z * (ny * 1.7f * sensitivity - 0.55f))
            .add(basisFwd.x * depth, basisFwd.y * depth, basisFwd.z * depth);
        prevAnchor.set(anchor);
        float kA = 1f - (float) Math.exp(-dtReal / 0.05f);
        float kW = 1f - (float) Math.exp(-dtReal / 0.045f);
        anchor.lerp(target, kA);
        float S = clamp(size * 5.2f, 0.55f, 1.5f);
        float kx = S * 1.9f * sensitivity, kz = S * 2.4f;
        for (int i = 0; i < 21; i++) {
            float dx = lm[i][0] - wx, dy = lm[i][1] - wy, dz = lm[i][2] - wz;
            target.set(anchor)
                .add(basisRight.x * -dx * kx, basisRight.y * -dx * kx, basisRight.z * -dx * kx)
                .add(basisUp.x * -dy * kx, basisUp.y * -dy * kx, basisUp.z * -dy * kx)
                .add(basisFwd.x * -dz * kz, basisFwd.y * -dz * kz, basisFwd.z * -dz * kz);
            world[i].lerp(target, present ? kW : 1f);
        }
        roll = (float) Math.atan2(lm[17][1] - lm[5][1], lm[17][0] - lm[5][0]);
        present = true;
        lastSeenMs = nowMs;
    }

    private final Vector3 pn1 = new Vector3(), pn2 = new Vector3(), pn = new Vector3();
    /** Palm normal in world space (v3 semantics: dorsal for right hand pre-negation). */
    public Vector3 palmNormalWorld(boolean handRight) {
        pn1.set(world[5]).sub(world[0]);
        pn2.set(world[17]).sub(world[0]);
        pn.set(pn1).crs(pn2);
        if (pn.len2() < 1e-9f) return pn.set(0, 0, -1);
        pn.nor();
        if (handRight) pn.scl(-1);
        return pn;
    }

    /* ---------------- gesture features ---------------- */
    public static class Features {
        public final boolean[] ext = new boolean[4];
        public boolean thumbExt;
        public int extCount;
        public float pinch;
        public boolean isFist, isOpen, isPoint, isPeace, isThree, isPinch, raised;
    }

    private static float d(float[][] lm, int a, int b) {
        float dx = lm[a][0] - lm[b][0], dy = lm[a][1] - lm[b][1], dz = lm[a][2] - lm[b][2];
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static void computeFeatures(float[][] lm, Features f) {
        float size = d(lm, 0, 9);
        if (size == 0) size = 0.001f;
        int[][] fingers = {{5, 6, 8}, {9, 10, 12}, {13, 14, 16}, {17, 18, 20}};
        int extTrue = 0;
        for (int i = 0; i < 4; i++) {
            f.ext[i] = d(lm, fingers[i][2], 0) > d(lm, fingers[i][1], 0) * 1.14f;
            if (f.ext[i]) extTrue++;
        }
        f.thumbExt = d(lm, 4, 17) > d(lm, 2, 17) * 1.05f;
        f.extCount = extTrue + (f.thumbExt ? 1 : 0);
        f.pinch = d(lm, 4, 8) / size;
        f.isFist = extTrue == 0;
        f.isOpen = extTrue >= 4;
        f.isPoint = f.ext[0] && !f.ext[1] && !f.ext[2] && !f.ext[3];
        f.isPeace = f.ext[0] && f.ext[1] && !f.ext[2] && !f.ext[3];
        f.isThree = f.ext[0] && f.ext[1] && f.ext[2] && !f.ext[3];
        f.isPinch = f.pinch < 0.42f;
        f.raised = lm[0][1] < 0.38f;
    }

    static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }
}
