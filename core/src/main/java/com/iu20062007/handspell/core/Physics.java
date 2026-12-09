package com.iu20062007.handspell.core;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Lightweight AABB physics — a direct port of the web version's solver
 * (gravity, ground bounce, stacking, sleep, pairwise min-axis resolution).
 * Bodies carry no GL objects; the game syncs model-instance transforms
 * from pos/euler each frame.
 */
public class Physics {
    public static final float GRAV = -19f;

    public enum Kind { BLOCK, HALF, PROP, DEBRIS, ORB, HOUSEPART }

    public static class Body {
        public final Vector3 pos = new Vector3();
        public final Vector3 half = new Vector3();
        public final Vector3 vel = new Vector3();
        public final Vector3 angVel = new Vector3();
        /** visual euler tumble (radians) */
        public float rx, ry, rz;
        public float hp = 30;
        public float mass = 1;
        public Kind kind = Kind.BLOCK;
        public boolean floating = false;
        public float baseY = 0, phase = 0;
        public boolean sleeping = false;
        public float sleepTime = 0;
        public boolean grabbed = false;
        public boolean dead = false;
        public boolean pendingShatter = false;
        public boolean flungAt = false;
        public long bornAtMs = 0;
        /** render link: index into the game's instance table, -1 = none */
        public int node = -1;
        /** World3D material kind for the linked box/sphere instance */
        public int mat = 0;
        /** base color for shatter particles */
        public int color = 0xffffff;

        public void wake() { sleeping = false; sleepTime = 0; }
        public void damage(float amount) {
            if (dead || pendingShatter) return;
            hp -= amount;
            wake();
            if (hp <= 0) pendingShatter = true;
        }
    }

    public final Array<Body> bodies = new Array<>();
    private final Array<Body> active = new Array<>();
    private final Vector3 tmp = new Vector3();

    public Body add(Body b) { bodies.add(b); return b; }

    public void remove(Body b) {
        b.dead = true;
        bodies.removeValue(b, true);
    }

    public int activeCount() {
        int n = 0;
        for (Body b : bodies) if (!b.sleeping && !b.floating) n++;
        return n;
    }

    public void step(float dt, Vector3 playerPos, long nowMs) {
        dt = Math.min(dt, 1f / 30f);
        for (Body b : bodies) {
            if (b.sleeping || b.grabbed || b.dead) continue;
            if (b.floating) {
                b.pos.y = b.baseY + MathUtils.sin(nowMs * 0.0016f + b.phase) * 0.3f;
                continue;
            }
            float fdx = b.pos.x - playerPos.x, fdz = b.pos.z - playerPos.z;
            if (fdx * fdx + fdz * fdz > 3600 && b.vel.len2() < 1.2f && b.pos.y <= b.half.y + 0.05f) {
                b.sleeping = true; b.vel.set(0, 0, 0); continue;
            }
            b.vel.y += GRAV * dt;
            float drag = b.pos.y > b.half.y + 0.02f ? 0.995f : 0.90f;
            b.vel.scl(drag);
            b.pos.add(tmp.set(b.vel).scl(dt));
            if (b.pos.y < b.half.y) {
                b.pos.y = b.half.y;
                if (Math.abs(b.vel.y) > 2.2f) b.vel.y = -b.vel.y * 0.22f;
                else b.vel.y = 0;
                b.vel.x *= 0.86f; b.vel.z *= 0.86f;
            }
            float sp = b.vel.len();
            if (sp > 3 && b.pos.y > b.half.y + 0.05f) {
                b.rx += b.angVel.x * dt; b.ry += b.angVel.y * dt; b.rz += b.angVel.z * dt;
            } else {
                float q = MathUtils.PI / 2f;
                b.rx = MathUtils.lerp(b.rx, Math.round(b.rx / q) * q, 0.25f);
                b.rz = MathUtils.lerp(b.rz, Math.round(b.rz / q) * q, 0.25f);
            }
            if (sp < 0.25f && b.pos.y <= b.half.y + 0.03f) {
                b.sleepTime += dt;
                if (b.sleepTime > 0.55f) { b.sleeping = true; b.vel.set(0, 0, 0); }
            } else b.sleepTime = 0;
            float rr = (float) Math.hypot(b.pos.x, b.pos.z);
            if (rr > 120) {
                b.pos.x *= 120 / rr; b.pos.z *= 120 / rr;
                b.vel.x *= -0.3f; b.vel.z *= -0.3f;
            }
        }
        // pairwise resolution
        active.clear();
        for (Body b : bodies) if (!b.dead && !b.floating) active.add(b);
        for (int i = 0; i < active.size; i++) {
            Body a = active.get(i);
            for (int j = i + 1; j < active.size; j++) {
                Body b = active.get(j);
                if (a.sleeping && b.sleeping) continue;
                float dx = b.pos.x - a.pos.x, dy = b.pos.y - a.pos.y, dz = b.pos.z - a.pos.z;
                float px = a.half.x + b.half.x - Math.abs(dx);
                float py = a.half.y + b.half.y - Math.abs(dy);
                float pz = a.half.z + b.half.z - Math.abs(dz);
                if (px <= 0 || py <= 0 || pz <= 0) continue;
                int axis; float pen, dir;
                if (py <= px && py <= pz) { axis = 1; pen = py; dir = dy >= 0 ? 1 : -1; }
                else if (px <= pz) { axis = 0; pen = px; dir = dx >= 0 ? 1 : -1; }
                else { axis = 2; pen = pz; dir = dz >= 0 ? 1 : -1; }
                boolean aStatic = a.sleeping || a.grabbed, bStatic = b.sleeping || b.grabbed;
                if (aStatic && bStatic) continue;
                float total = (aStatic ? 0 : 1f / a.mass) + (bStatic ? 0 : 1f / b.mass);
                if (total == 0) continue;
                float pushA = aStatic ? 0 : pen * (1f / a.mass) / total;
                float pushB = bStatic ? 0 : pen * (1f / b.mass) / total;
                if (!aStatic) { addAxis(a.pos, axis, -dir * pushA); a.wake(); }
                if (!bStatic) { addAxis(b.pos, axis, dir * pushB); b.wake(); }
                if (axis == 1) {
                    Body lower = dir > 0 ? a : b, upper = dir > 0 ? b : a;
                    if (!upper.grabbed && upper.vel.y < 0) upper.vel.y = Math.max(upper.vel.y, lower.vel.y);
                    upper.vel.x = MathUtils.lerp(upper.vel.x, lower.vel.x, 0.2f);
                    upper.vel.z = MathUtils.lerp(upper.vel.z, lower.vel.z, 0.2f);
                } else {
                    float rel = (getAxis(b.vel, axis) - getAxis(a.vel, axis)) * dir;
                    if (rel < 0) {
                        float imp = -rel * 0.4f;
                        if (!aStatic) addAxis(a.vel, axis, -dir * imp * (a.mass <= b.mass ? 1 : 0.5f));
                        if (!bStatic) addAxis(b.vel, axis, dir * imp * (b.mass <= a.mass ? 1 : 0.5f));
                    }
                }
            }
        }
    }

    private static float getAxis(Vector3 v, int axis) { return axis == 0 ? v.x : axis == 1 ? v.y : v.z; }
    private static void addAxis(Vector3 v, int axis, float d) {
        if (axis == 0) v.x += d; else if (axis == 1) v.y += d; else v.z += d;
    }

    /** Radial impulse + damage. Returns the number of bodies hit. */
    public int applyExplosion(Vector3 center, float radius, float power, float damageAmt) {
        int hit = 0;
        for (Body b : bodies) {
            if (b.dead || b.floating) continue;
            float d = b.pos.dst(center);
            if (d > radius + Math.max(b.half.x, b.half.z)) continue;
            float f = clamp(1f - d / (radius + 1.5f), 0.15f, 1f);
            tmp.set(b.pos).sub(center);
            tmp.y = Math.abs(tmp.y) + 0.9f;
            tmp.nor();
            b.wake();
            b.vel.add(tmp.scl(power * f * (1.6f / b.mass + 0.5f)));
            b.angVel.set(MathUtils.random(-4f, 4f), MathUtils.random(-4f, 4f), MathUtils.random(-4f, 4f));
            b.damage(damageAmt * f);
            hit++;
        }
        return hit;
    }

    static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }
}
