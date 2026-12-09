package com.iu20062007.handspell.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * Particle + transient-effect rendering.
 * Particles: CPU billboard pools (one dynamic Mesh per sprite texture) —
 * glow/flame additive, smoke/snow alpha. Lightning, magic circles,
 * shockwaves and the slash plane are drawn as world-space line/fill
 * geometry through ShapeRenderer under the camera projection.
 */
public class Fx {
    public enum Pool { GLOW, FLAME, SMOKE, SNOW }

    private static class PPool {
        final int max;
        int alive = 0;
        final float[] px, py, pz, vx, vy, vz, life, maxLife, size, grav, r, g, b, grow;
        final float[] verts;
        Mesh mesh;
        Texture tex;
        boolean additive;
        PPool(int max) {
            this.max = max;
            px = new float[max]; py = new float[max]; pz = new float[max];
            vx = new float[max]; vy = new float[max]; vz = new float[max];
            life = new float[max]; maxLife = new float[max];
            size = new float[max]; grav = new float[max];
            r = new float[max]; g = new float[max]; b = new float[max];
            grow = new float[max];
            verts = new float[max * 4 * 9];
        }
        void kill(int i) {
            int last = --alive;
            if (i != last) {
                px[i]=px[last]; py[i]=py[last]; pz[i]=pz[last];
                vx[i]=vx[last]; vy[i]=vy[last]; vz[i]=vz[last];
                life[i]=life[last]; maxLife[i]=maxLife[last];
                size[i]=size[last]; grav[i]=grav[last];
                r[i]=r[last]; g[i]=g[last]; b[i]=b[last]; grow[i]=grow[last];
            }
        }
    }

    private final PPool glow = new PPool(1400);
    private final PPool flame = new PPool(700);
    private final PPool smoke = new PPool(450);
    private final PPool snow = new PPool(450);
    private ShaderProgram shader;
    public float particleMul = 0.75f;

    private static final String VERT =
        "attribute vec4 a_position;\nattribute vec4 a_color;\nattribute vec2 a_texCoord;\n" +
        "uniform mat4 u_projView;\nvarying vec4 v_color;\nvarying vec2 v_uv;\n" +
        "void main(){ v_color = a_color; v_uv = a_texCoord; gl_Position = u_projView * a_position; }\n";
    private static final String FRAG =
        "#ifdef GL_ES\nprecision mediump float;\n#endif\n" +
        "uniform sampler2D u_texture;\nvarying vec4 v_color;\nvarying vec2 v_uv;\n" +
        "void main(){ vec4 t = texture2D(u_texture, v_uv); gl_FragColor = vec4(v_color.rgb, v_color.a * t.a); }\n";

    public void load() {
        shader = new ShaderProgram(VERT, FRAG);
        if (!shader.isCompiled()) Gdx.app.error("Fx", "particle shader: " + shader.getLog());
        glow.tex = loadTex("particles/glow.png"); glow.additive = true;
        flame.tex = loadTex("particles/flame.png"); flame.additive = true;
        smoke.tex = loadTex("particles/smoke.png"); smoke.additive = false;
        snow.tex = loadTex("particles/snow.png"); snow.additive = false;
        for (PPool p : new PPool[]{glow, flame, smoke, snow}) p.mesh = buildMesh(p);
    }

    private Texture loadTex(String path) {
        Texture t = new Texture(Gdx.files.internal(path));
        t.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        return t;
    }

    private Mesh buildMesh(PPool p) {
        Mesh m = new Mesh(true, p.max * 4, p.max * 6,
            new VertexAttribute(VertexAttributes.Usage.Position, 3, "a_position"),
            new VertexAttribute(VertexAttributes.Usage.ColorUnpacked, 4, "a_color"),
            new VertexAttribute(VertexAttributes.Usage.TextureCoordinates, 1, "a_texCoord"));
        short[] idx = new short[p.max * 6];
        for (int i = 0; i < p.max; i++) {
            int v = i * 4, o = i * 6;
            idx[o] = (short) v; idx[o + 1] = (short) (v + 1); idx[o + 2] = (short) (v + 2);
            idx[o + 3] = (short) (v + 2); idx[o + 4] = (short) (v + 3); idx[o + 5] = (short) v;
        }
        m.setIndices(idx);
        return m;
    }

    private PPool pool(Pool kind) {
        switch (kind) { case FLAME: return flame; case SMOKE: return smoke; case SNOW: return snow; default: return glow; }
    }

    private final Color cA = new Color(), cB = new Color();
    /** Spawn a burst. Colors lerp randomly between colorHex and color2Hex. */
    public void spawn(Pool kind, Vector3 origin, int count, int colorHex, int color2Hex,
                      float spMin, float spMax, float lifeMin, float lifeMax,
                      float grav, float size, float upBias) {
        count = Math.max(1, Math.round(count * particleMul));
        PPool p = pool(kind);
        Color.argb8888ToColor(cA, 0xff000000 | colorHex);
        Color.argb8888ToColor(cB, 0xff000000 | color2Hex);
        for (int n = 0; n < count; n++) {
            if (p.alive >= p.max) return;
            int i = p.alive++;
            p.px[i] = origin.x; p.py[i] = origin.y; p.pz[i] = origin.z;
            float th = MathUtils.random(0f, MathUtils.PI2);
            float ph = (float) Math.acos(MathUtils.random(-1f, 1f));
            float sp = MathUtils.random(spMin, spMax);
            p.vx[i] = (float) (Math.sin(ph) * Math.cos(th)) * sp;
            p.vy[i] = (float) Math.cos(ph) * sp + upBias;
            p.vz[i] = (float) (Math.sin(ph) * Math.sin(th)) * sp;
            p.maxLife[i] = p.life[i] = MathUtils.random(lifeMin, lifeMax);
            p.size[i] = size * MathUtils.random(0.7f, 1.3f);
            p.grav[i] = grav;
            float f = MathUtils.random();
            p.r[i] = cA.r + (cB.r - cA.r) * f;
            p.g[i] = cA.g + (cB.g - cA.g) * f;
            p.b[i] = cA.b + (cB.b - cA.b) * f;
            p.grow[i] = kind == Pool.SMOKE ? 1.6f : 0.4f;
        }
    }

    /** One soft round sprite that stays (sun corona, orb glow, charge light). */
    public void spawnOne(Pool kind, Vector3 pos, int colorHex, float size, float life) {
        PPool p = pool(kind);
        if (p.alive >= p.max) return;
        int i = p.alive++;
        p.px[i] = pos.x; p.py[i] = pos.y; p.pz[i] = pos.z;
        p.vx[i] = p.vy[i] = p.vz[i] = 0;
        p.maxLife[i] = p.life[i] = life;
        p.size[i] = size; p.grav[i] = 0;
        Color.argb8888ToColor(cA, 0xff000000 | colorHex);
        p.r[i] = cA.r; p.g[i] = cA.g; p.b[i] = cA.b;
        p.grow[i] = 0;
    }

    public void update(float dt) {
        for (PPool p : new PPool[]{glow, flame, smoke, snow}) {
            for (int i = p.alive - 1; i >= 0; i--) {
                p.life[i] -= dt;
                if (p.life[i] <= 0) { p.kill(i); continue; }
                p.vy[i] += p.grav[i] * dt;
                p.px[i] += p.vx[i] * dt;
                p.py[i] += p.vy[i] * dt;
                p.pz[i] += p.vz[i] * dt;
                if (p.py[i] < 0.05f && p.grav[i] < 0) { p.py[i] = 0.05f; p.vy[i] = 0; }
            }
        }
        updateStrikes(dt);
        updateWaves(dt);
    }

    private final Vector3 right = new Vector3(), up = new Vector3(), corner = new Vector3();
    public void render(Vector3 camPos, Vector3 camDir, Vector3 camUp, com.badlogic.gdx.math.Matrix4 projView) {
        right.set(camDir).crs(camUp).nor();
        up.set(right).crs(camDir).nor();
        shader.begin();
        shader.setUniformMatrix("u_projView", projView);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glDepthMask(false);
        renderPool(glow, shader);
        renderPool(flame, shader);
        renderPool(snow, shader);
        renderPool(smoke, shader);
        Gdx.gl.glDepthMask(true);
        Gdx.gl.glDisable(GL20.GL_BLEND);
        shader.end();
    }

    private void renderPool(PPool p, ShaderProgram sh) {
        if (p.alive == 0) return;
        float[] v = p.verts;
        int o = 0;
        for (int i = 0; i < p.alive; i++) {
            float lf = p.life[i] / p.maxLife[i];
            float alpha = lf < 0.6f ? lf / 0.6f : 1f;
            float sz = p.size[i] * (1f + p.grow[i] * (1f - lf)) * 0.5f;
            float cx = p.px[i], cy = p.py[i], cz = p.pz[i];
            // 4 corners: (-r-u), (r-u), (r+u), (-r+u)
            for (int k = 0; k < 4; k++) {
                float sx = (k == 1 || k == 2) ? 1 : -1;
                float sy = (k >= 2) ? 1 : -1;
                corner.set(cx + (right.x * sx + up.x * sy) * sz,
                           cy + (right.y * sx + up.y * sy) * sz,
                           cz + (right.z * sx + up.z * sy) * sz);
                v[o++] = corner.x; v[o++] = corner.y; v[o++] = corner.z;
                v[o++] = p.r[i]; v[o++] = p.g[i]; v[o++] = p.b[i]; v[o++] = alpha;
                v[o++] = (k == 1 || k == 2) ? 1 : 0;
                v[o++] = (k >= 2) ? 0 : 1;
            }
        }
        p.mesh.setVertices(v, 0, o);
        if (p.additive) Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        else Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        p.tex.bind(0);
        sh.setUniformi("u_texture", 0);
        p.mesh.render(sh, GL20.GL_TRIANGLES, 0, p.alive * 6);
    }

    public int aliveCount() { return glow.alive + flame.alive + smoke.alive + snow.alive; }

    /* ---------------- lightning ---------------- */
    public static class Strike {
        public final Array<Vector3> pts = new Array<>();
        public float ttl, maxTtl;
        public int color;
    }
    public final Array<Strike> strikes = new Array<>();

    /** Jagged bolt from->to (port of the web boltLine/lightningStrike look). */
    public void lightning(Vector3 from, Vector3 to, int colorHex, float durSec, boolean branches) {
        Strike s = new Strike();
        s.ttl = s.maxTtl = durSec; s.color = colorHex;
        int segs = 9;
        Vector3 prev = new Vector3(from);
        s.pts.add(new Vector3(from));
        for (int i = 1; i < segs; i++) {
            float f = i / (float) segs;
            Vector3 p = new Vector3().set(from).lerp(to, f);
            if (i > 0 && i < segs - 1) {
                p.x += MathUtils.random(-0.55f, 0.55f) * (1 - Math.abs(f - 0.5f));
                p.z += MathUtils.random(-0.55f, 0.55f) * (1 - Math.abs(f - 0.5f));
                p.y += MathUtils.random(-0.2f, 0.2f);
            }
            s.pts.add(p);
            prev = p;
        }
        s.pts.add(new Vector3(to));
        strikes.add(s);
        if (branches) {
            for (int b = 0; b < 2; b++) {
                Strike br = new Strike();
                br.ttl = br.maxTtl = durSec * 0.7f; br.color = colorHex;
                Vector3 start = s.pts.get(2 + b * 3);
                Vector3 end = new Vector3(start).add(MathUtils.random(-1.6f, 1.6f), MathUtils.random(-1.2f, 0.2f), MathUtils.random(-1.6f, 1.6f));
                br.pts.add(new Vector3(start));
                br.pts.add(new Vector3().set(start).lerp(end, 0.5f).add(0.2f, 0.1f, 0.2f));
                br.pts.add(end);
                strikes.add(br);
            }
        }
        spawn(Pool.GLOW, to, 8, 0xbfe6ff, 0xffffff, 0.5f, 2.4f, 0.15f, 0.35f, 0, 1.1f, 0);
    }

    private void updateStrikes(float dt) {
        for (int i = strikes.size - 1; i >= 0; i--) {
            Strike s = strikes.get(i);
            s.ttl -= dt;
            if (s.ttl <= 0) strikes.removeIndex(i);
        }
    }

    /* ---------------- shockwaves ---------------- */
    public static class Wave { public Vector3 center; public float maxR, ttl, dur; public int color; }
    public final Array<Wave> waves = new Array<>();
    public void shockwave(Vector3 center, float maxR, int colorHex, float dur) {
        Wave w = new Wave();
        w.center = new Vector3(center); w.maxR = maxR; w.ttl = w.dur = dur; w.color = colorHex;
        waves.add(w);
    }
    private void updateWaves(float dt) {
        for (int i = waves.size - 1; i >= 0; i--) {
            Wave w = waves.get(i);
            w.ttl -= dt;
            if (w.ttl <= 0) waves.removeIndex(i);
        }
    }

    /* ---------------- world-space line/fill drawing ---------------- */
    private final Color col = new Color();
    /** Draw strikes + waves + a flat ring. Call inside shapes.begin/end management here. */
    public void renderLines(ShapeRenderer shapes) {
        if (strikes.size == 0 && waves.size == 0) return;
        shapes.begin(ShapeRenderer.ShapeType.Line);
        for (Strike s : strikes) {
            float a = Math.max(0, s.ttl / s.maxTtl);
            Color.argb8888ToColor(col, 0xff000000 | s.color);
            shapes.setColor(col.r, col.g, col.b, a);
            for (int i = 1; i < s.pts.size; i++) {
                Vector3 p0 = s.pts.get(i - 1), p1 = s.pts.get(i);
                shapes.line(p0.x, p0.y, p0.z, p1.x, p1.y, p1.z);
            }
        }
        for (Wave w : waves) {
            float f = 1f - w.ttl / w.dur;
            float r = 0.3f + w.maxR * f;
            Color.argb8888ToColor(col, 0xff000000 | w.color);
            shapes.setColor(col.r, col.g, col.b, (1f - f) * 0.9f);
            ring(shapes, w.center.x, Math.max(0.08f, w.center.y) + 0.06f, w.center.z, r, 40);
        }
        shapes.end();
    }

    /** Flat ring in the XZ plane. */
    public static void ring(ShapeRenderer shapes, float cx, float cy, float cz, float r, int segs) {
        for (int i = 0; i < segs; i++) {
            float a0 = i / (float) segs * MathUtils.PI2, a1 = (i + 1) / (float) segs * MathUtils.PI2;
            shapes.line(cx + MathUtils.cos(a0) * r, cy, cz + MathUtils.sin(a0) * r,
                        cx + MathUtils.cos(a1) * r, cy, cz + MathUtils.sin(a1) * r);
        }
    }

    /** Magic circle: two rings + radial ticks, rotating. */
    public void magicCircle(ShapeRenderer shapes, Vector3 center, float radius, float rot, int colorHex, float alpha) {
        Color.argb8888ToColor(col, 0xff000000 | colorHex);
        shapes.setColor(col.r, col.g, col.b, alpha);
        float cy = Math.max(0.07f, center.y) + 0.05f;
        ring(shapes, center.x, cy, center.z, radius, 44);
        ring(shapes, center.x, cy, center.z, radius * 0.72f, 36);
        for (int i = 0; i < 12; i++) {
            float a = rot + i / 12f * MathUtils.PI2;
            float c = MathUtils.cos(a), s = MathUtils.sin(a);
            shapes.line(center.x + c * radius * 0.72f, cy, center.z + s * radius * 0.72f,
                        center.x + c * radius, cy, center.z + s * radius);
        }
    }

    public void dispose() {
        if (shader != null) shader.dispose();
        for (PPool p : new PPool[]{glow, flame, smoke, snow}) {
            if (p.mesh != null) p.mesh.dispose();
            if (p.tex != null) p.tex.dispose();
        }
    }
}
