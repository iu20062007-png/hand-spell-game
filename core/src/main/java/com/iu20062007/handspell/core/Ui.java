package com.iu20062007.handspell.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.viewport.ExtendViewport;

/**
 * Immediate-mode UI in a 1280×720 virtual space (ExtendViewport, y-up).
 * Panels/buttons/sliders/segments/joystick drawn with ShapeRenderer +
 * text labels from the TextFactory (Arabic-shaped textures). Touch:
 * pointers are classified each frame — joystick capture, button taps
 * (justDown), and leftover drags become look-around deltas for the game.
 */
public class Ui {
    public final ExtendViewport viewport;
    public final OrthographicCamera cam;
    public final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch;
    private final TextFactory texts;

    public static class Ptr {
        public float x, y, px, py;
        public boolean down, justDown, justUp, consumed;
        public int dragId = -1; // 1 = look drag
        // v4.1 tap detection (touch-mode casting): where/when the press
        // started, in virtual coords (downX/downY) and device px (sx/sy).
        public float downX, downY, sx, sy;
        public long downT;
    }
    public final Ptr[] ptrs = new Ptr[5];
    public float lookDX, lookDY;
    private int lookPointer = -1;

    // joystick state
    public float joyX, joyY; // -1..1 (y up positive = forward)
    public boolean joyActive = false;
    private int joyPointer = -1;
    public float joyBaseX = 150, joyBaseY = 140, joyRadius = 105;

    private final Vector3 tmp3 = new Vector3();
    private final Color col = new Color();

    public Ui(SpriteBatch batch, TextFactory texts) {
        this.batch = batch;
        this.texts = texts;
        cam = new OrthographicCamera();
        viewport = new ExtendViewport(1280, 720, cam);
        for (int i = 0; i < ptrs.length; i++) ptrs[i] = new Ptr();
    }

    public void resize(int w, int h) { viewport.update(w, h, true); }
    public float width() { return viewport.getWorldWidth(); }
    public float height() { return viewport.getWorldHeight(); }

    public void beginFrame() {
        lookDX = 0; lookDY = 0;
        for (int i = 0; i < ptrs.length; i++) {
            Ptr p = ptrs[i];
            p.px = p.x; p.py = p.y;
            boolean was = p.down;
            p.down = Gdx.input.isTouched(i);
            if (p.down) {
                p.sx = Gdx.input.getX(i); p.sy = Gdx.input.getY(i);
                tmp3.set(p.sx, p.sy, 0);
                viewport.unproject(tmp3);
                p.x = tmp3.x; p.y = tmp3.y;
                if (!was) { p.px = p.x; p.py = p.y; }
            }
            p.justDown = p.down && !was;
            p.justUp = !p.down && was;
            if (p.justDown) {
                p.consumed = false;
                p.downX = p.x; p.downY = p.y;
                p.downT = com.badlogic.gdx.utils.TimeUtils.millis();
            }
            if (!p.down) { p.dragId = -1; if (joyPointer == i) { joyPointer = -1; joyActive = false; joyX = joyY = 0; } if (lookPointer == i) lookPointer = -1; }
        }
        // joystick capture
        if (joyPointer < 0) {
            for (int i = 0; i < ptrs.length; i++) {
                Ptr p = ptrs[i];
                if (p.justDown && !p.consumed && Math.hypot(p.x - joyBaseX, p.y - joyBaseY) < joyRadius + 35) {
                    joyPointer = i; joyActive = true; p.consumed = true; p.dragId = 2;
                    break;
                }
            }
        }
        if (joyPointer >= 0) {
            Ptr p = ptrs[joyPointer];
            float dx = p.x - joyBaseX, dy = p.y - joyBaseY;
            float len = (float) Math.hypot(dx, dy);
            float max = 62;
            if (len > max) { dx *= max / len; dy *= max / len; }
            joyX = dx / max; joyY = dy / max;
        }
        // look drag: first unconsumed down pointer not on the joystick
        if (lookPointer < 0) {
            for (int i = 0; i < ptrs.length; i++) {
                Ptr p = ptrs[i];
                if (p.down && !p.consumed && p.dragId != 2) { lookPointer = i; p.dragId = 1; break; }
            }
        }
        if (lookPointer >= 0) {
            Ptr p = ptrs[lookPointer];
            lookDX = p.x - p.px; lookDY = p.y - p.py;
        }
    }

    /** Mark the region as button-consumed so taps there don't rotate the view. */
    public boolean tapped(float x, float y, float w, float h) {
        for (Ptr p : ptrs) {
            if (p.justDown && p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h) {
                p.consumed = true;
                if (p.dragId == 1) { p.dragId = -1; if (lookPointer >= 0 && ptrs[lookPointer] == p) lookPointer = -1; }
                return true;
            }
        }
        return false;
    }

    public boolean pointerDownIn(float x, float y, float w, float h) {
        for (Ptr p : ptrs) if (p.down && p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h) return true;
        return false;
    }

    /* ---------------- drawing ---------------- */
    public void beginShapes() {
        shapes.setProjectionMatrix(cam.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
    }
    public void endShapes() { shapes.end(); }

    public void setColorHex(int hex, float alpha) {
        Color.argb8888ToColor(col, 0xff000000 | hex);
        shapes.setColor(col.r, col.g, col.b, alpha);
    }

    public void roundedRect(float x, float y, float w, float h, float r, int hex, float alpha) {
        setColorHex(hex, alpha);
        shapes.rect(x + r, y, w - 2 * r, h);
        shapes.rect(x, y + r, w, h - 2 * r);
        shapes.circle(x + r, y + r, r);
        shapes.circle(x + w - r, y + r, r);
        shapes.circle(x + r, y + h - r, r);
        shapes.circle(x + w - r, y + h - r, r);
    }

    public void panel(float x, float y, float w, float h) {
        roundedRect(x, y, w, h, 18, 0x141b38, 0.88f);
        roundedRect(x + 3, y + 3, w - 6, h - 6, 15, 0x232c52, 0.55f);
    }

    /** Draws a button; returns true when tapped. Call tapped() separately BEFORE drawing if hit priority matters. */
    public void buttonDraw(float x, float y, float w, float h, int hex, boolean pressed) {
        roundedRect(x, y + (pressed ? 0 : 4), w, h, 14, 0x000000, 0.35f);
        roundedRect(x, y + (pressed ? 4 : 6), w, h, 14, hex, 0.96f);
    }

    public void label(String text, float cx, float cy, float size, int argb) {
        label(text, cx, cy, size, argb, true);
    }

    public void label(String text, float cx, float cy, float size, int argb, boolean centered) {
        TextFactory.Label l = texts.make(text, size, argb);
        if (l == null) return;
        float dx = centered ? cx - l.w / 2 : cx;
        batch.draw(l.tex, dx, cy - l.h / 2);
    }

    /** Right-aligned label: the text's RIGHT edge sits at rightX, the text
     *  extends leftward (the correct anchor for RTL/Arabic labels). Returns
     *  the label's left edge, so another label can be placed left of it. */
    public float labelRight(String text, float rightX, float cy, float size, int argb) {
        TextFactory.Label l = texts.make(text, size, argb);
        if (l == null) return rightX;
        batch.draw(l.tex, rightX - l.w, cy - l.h / 2);
        return rightX - l.w;
    }

    /** Centered label with its TOP edge exactly at topY, shrinking the
     *  text size until the measured width fits maxW — so a header line
     *  can never clip off the top of the screen or spill past the side
     *  edges, whatever the device font metrics are. Returns the label's
     *  bottom edge, so the next line can stack directly under it.
     *  Must be called between beginBatch()/endBatch(). */
    public float labelFitTop(String text, float cx, float topY, float size, int argb, float maxW) {
        TextFactory.Label l = texts.make(text, size, argb);
        if (l == null) return topY;
        if (l.w > maxW && l.w > 0) {
            TextFactory.Label fitted = texts.make(text, Math.max(10f, size * (maxW / l.w) * 0.98f), argb);
            if (fitted != null) l = fitted;
        }
        batch.draw(l.tex, cx - l.w / 2, topY - l.h);
        return topY - l.h;
    }

    public void beginBatch() {
        batch.setProjectionMatrix(cam.combined);
        batch.begin();
    }
    public void endBatch() { batch.end(); }

    /** Slider row: label at left, track right. Returns (possibly new) value 0..1. */
    public float slider(float x, float y, float w, float value) {
        float trackX = x, trackW = w, trackY = y;
        for (Ptr p : ptrs) {
            if (p.down && p.y > trackY - 16 && p.y < trackY + 16 && p.x > trackX - 20 && p.x < trackX + trackW + 20) {
                value = MathUtils.clamp((p.x - trackX) / trackW, 0, 1);
                p.consumed = true;
                if (p.dragId == 1) { p.dragId = -1; lookPointer = -1; }
            }
        }
        setColorHex(0x39406e, 1);
        shapes.rect(trackX, trackY - 4, trackW, 8);
        setColorHex(0xffc93a, 1);
        shapes.rect(trackX, trackY - 4, trackW * value, 8);
        shapes.circle(trackX + trackW * value, trackY, 13);
        setColorHex(0xffffff, 1);
        shapes.circle(trackX + trackW * value, trackY, 8);
        return value;
    }

    public void drawJoystick() {
        setColorHex(0xffffff, 0.16f);
        shapes.circle(joyBaseX, joyBaseY, joyRadius);
        setColorHex(0xffffff, 0.28f);
        shapes.circle(joyBaseX, joyBaseY, joyRadius * 0.92f);
        float kx = joyBaseX + joyX * 62, ky = joyBaseY + joyY * 62;
        setColorHex(0xffc93a, 0.9f);
        shapes.circle(kx, ky, 40);
        setColorHex(0xffe9a8, 0.95f);
        shapes.circle(kx, ky, 30);
    }

    /** Spell icon: colored disc + geometric glyph. Manages its own begin/end —
     *  call it while the ShapeRenderer is NOT begun. */
    public void spellIcon(String id, float cx, float cy, float r, boolean active) {
        int gc = SpellBook.SPELLS[0].color;
        for (SpellBook.Spell s : SpellBook.SPELLS) if (s.id.equals(id)) gc = s.color;
        shapes.setProjectionMatrix(cam.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(0, 0, 0, 0.35f);
        shapes.circle(cx, cy - 3, r + (active ? 5 : 2));
        setColorHex(active ? 0x2c3568 : 0x1b2142, 0.97f);
        shapes.circle(cx, cy, r + (active ? 5 : 2));
        shapes.end();
        shapes.begin(ShapeRenderer.ShapeType.Line);
        Color.argb8888ToColor(col, 0xff000000 | gc);
        shapes.setColor(col);
        shapes.circle(cx, cy, r - 3);
        glyphLines(id, cx, cy, r * 0.52f);
        shapes.end();
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        Color.argb8888ToColor(col, 0xff000000 | gc);
        shapes.setColor(col);
        glyph(id, cx, cy, r * 0.52f);
        shapes.end();
    }

    private void glyphLines(String id, float cx, float cy, float s) {
        switch (id) {
            case "ice":
                for (int i = 0; i < 3; i++) {
                    float a = i / 3f * MathUtils.PI;
                    shapes.line(cx - MathUtils.cos(a) * s, cy - MathUtils.sin(a) * s, cx + MathUtils.cos(a) * s, cy + MathUtils.sin(a) * s);
                }
                break;
            case "tornado":
                for (int ring = 0; ring < 3; ring++) {
                    float rr = s * (1f - ring * 0.28f);
                    shapes.arc(cx, cy + s * 0.5f - ring * s * 0.45f, rr, ring * 40, 250, 16);
                }
                break;
            case "gravity":
                shapes.circle(cx, cy, s * 0.4f);
                break;
            case "cleave":
                shapes.arc(cx - s * 0.3f, cy, s * 0.62f, -60, 200, 14);
                shapes.arc(cx + s * 0.3f, cy, s * 0.62f, 40, 200, 14);
                break;
            default:
                break;
        }
    }

    private void glyph(String id, float cx, float cy, float s) {
        switch (id) {
            case "zenith": {
                shapes.circle(cx, cy, s * 0.45f);
                for (int i = 0; i < 8; i++) {
                    float a = i / 8f * MathUtils.PI2;
                    shapes.rectLine(cx + MathUtils.cos(a) * s * 0.6f, cy + MathUtils.sin(a) * s * 0.6f,
                        cx + MathUtils.cos(a) * s * 0.95f, cy + MathUtils.sin(a) * s * 0.95f, 3);
                }
                break;
            }
            case "explosion": {
                for (int i = 0; i < 8; i++) {
                    float a = i / 8f * MathUtils.PI2 + 0.3f;
                    float len = (i % 2 == 0) ? s : s * 0.6f;
                    shapes.rectLine(cx, cy, cx + MathUtils.cos(a) * len, cy + MathUtils.sin(a) * len, 3.5f);
                }
                shapes.circle(cx, cy, s * 0.3f);
                break;
            }
            case "zeus": {
                shapes.triangle(cx + s * 0.25f, cy + s, cx - s * 0.35f, cy - s * 0.05f, cx + s * 0.02f, cy - s * 0.05f);
                shapes.triangle(cx + s * 0.02f, cy - s * 0.05f, cx - s * 0.25f, cy - s, cx + s * 0.42f, cy - s * 0.05f);
                break;
            }
            case "ice": {
                shapes.circle(cx, cy, s * 0.18f);
                break;
            }
            case "meteor": {
                shapes.circle(cx + s * 0.25f, cy - s * 0.25f, s * 0.42f);
                for (int i = -1; i <= 1; i++) {
                    shapes.rectLine(cx + s * 0.05f, cy - s * 0.05f, cx - s * 0.8f, cy + s * 0.7f + i * s * 0.25f, 3);
                }
                break;
            }
            case "slash": {
                shapes.rectLine(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f, 6);
                shapes.rectLine(cx - s * 0.45f, cy - s * 0.95f, cx + s * 0.95f, cy + s * 0.45f, 2.5f);
                break;
            }
            case "tornado": {
                break; // spiral drawn in glyphLines
            }
            case "gravity": {
                for (int i = 0; i < 4; i++) {
                    float a = i / 4f * MathUtils.PI2 + 0.78f;
                    float x1 = cx + MathUtils.cos(a) * s, y1 = cy + MathUtils.sin(a) * s;
                    float x2 = cx + MathUtils.cos(a) * s * 0.5f, y2 = cy + MathUtils.sin(a) * s * 0.5f;
                    shapes.rectLine(x1, y1, x2, y2, 3.5f);
                }
                shapes.circle(cx, cy, s * 0.2f);
                break;
            }
            case "vermillion": {
                shapes.triangle(cx, cy + s, cx - s * 0.7f, cy - s * 0.7f, cx + s * 0.7f, cy - s * 0.7f);
                shapes.circle(cx, cy - s * 0.1f, s * 0.22f);
                break;
            }
            default: { // cleave: center dot (arcs drawn in glyphLines)
                shapes.circle(cx, cy, s * 0.16f);
                break;
            }
        }
    }

    public void dispose() { shapes.dispose(); }
}
