package com.iu20062007.handspell;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.iu20062007.handspell.core.TextFactory;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Text → Texture via Android Canvas/Paint (native Arabic shaping + bidi).
 * Renders at 2× the UI size for crispness; must be called on the GL thread
 * (the game only calls it from create/render).
 */
public class AndroidTextFactory implements TextFactory {
    private static final float SCALE = 2f;
    private final Map<String, Label> cache = new HashMap<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Override
    public Label make(String text, float size, int argb) {
        String key = text + "|" + size + "|" + argb;
        Label hit = cache.get(key);
        if (hit != null) return hit;
        try {
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(size * SCALE);
            paint.setColor(argb);
            float tw = paint.measureText(text);
            Paint.FontMetrics fm = paint.getFontMetrics();
            float th = fm.descent - fm.ascent;
            int bw = Math.max(2, (int) Math.ceil(tw) + 8);
            int bh = Math.max(2, (int) Math.ceil(th) + 8);
            Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawText(text, 4, 4 - fm.ascent, paint);
            int[] px = new int[bw * bh];
            bmp.getPixels(px, 0, bw, 0, 0, bw, bh);
            Pixmap pix = new Pixmap(bw, bh, Pixmap.Format.RGBA8888);
            ByteBuffer buf = pix.getPixels();
            buf.clear();
            for (int c : px) {
                buf.put((byte) ((c >> 16) & 0xff));
                buf.put((byte) ((c >> 8) & 0xff));
                buf.put((byte) (c & 0xff));
                buf.put((byte) ((c >> 24) & 0xff));
            }
            buf.rewind();
            Texture tex = new Texture(pix);
            tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            pix.dispose();
            bmp.recycle();
            Label label = new Label(tex, bw / SCALE, bh / SCALE);
            if (cache.size() > 220) disposeAll();
            cache.put(key, label);
            return label;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void disposeAll() {
        for (Label l : cache.values()) if (l.tex != null) l.tex.dispose();
        cache.clear();
    }
}
