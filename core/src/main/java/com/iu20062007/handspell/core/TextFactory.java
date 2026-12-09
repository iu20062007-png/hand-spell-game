package com.iu20062007.handspell.core;

import com.badlogic.gdx.graphics.Texture;

/**
 * Renders a text string to a Texture. The Android implementation uses
 * android.graphics.Canvas/Paint, which shapes Arabic correctly (LibGDX's
 * BitmapFont does not shape Arabic). Sizes are in UI units of the
 * 1280×720 virtual UI space; the factory renders at density scale.
 */
public interface TextFactory {
    class Label {
        public Texture tex;
        public float w, h; // size in UI units
        public Label(Texture tex, float w, float h) { this.tex = tex; this.w = w; this.h = h; }
    }
    /** size = text height in UI units. argb = text color. Returns null on failure. */
    Label make(String text, float size, int argb);
    void disposeAll();
}
