package com.iu20062007.handspell.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;

/** Game settings, persisted via LibGDX Preferences (port of the web v3 set). */
public class Settings {
    public boolean musicOn = true;
    public float musicVol = 0.7f;
    public boolean sfxOn = true;
    public float sfxVol = 0.85f;
    /** 0=خفيف 1=وسط 2=عالي 3=واقعي */
    public int graphics = 1;
    public float sensitivity = 1.0f;
    public float holdTime = 1.0f;
    public boolean handRight = true;
    public boolean pipOn = true;
    /** 0=S 1=M 2=L */
    public int pipSize = 1;
    /** 0=تلقائي 30 60 90 120 */
    public int fpsTarget = 0;
    public boolean fpsCounter = true;
    public boolean trackingLines = true;

    public static final String[] GFX_NAMES = {"خفيف", "وسط", "عالي", "واقعي"};
    /** Per-tier: render scale, shadow map size (0=off), particle multiplier.
     *  v4.5: every tier now differs visibly — عالي dropped to 0.9 scale so
     *  واقعي (1.0, no cap) is a real step up, not a twin of عالي. */
    public static final float[] GFX_SCALE = {0.55f, 0.75f, 0.9f, 1.0f};
    public static final int[] GFX_SHADOW = {0, 1024, 2048, 2048};
    public static final float[] GFX_PARTICLES = {0.4f, 0.75f, 1.0f, 1.0f};

    private Preferences prefs;

    public void load() {
        try {
            prefs = Gdx.app.getPreferences("handspell-settings");
            musicOn = prefs.getBoolean("musicOn", musicOn);
            musicVol = prefs.getFloat("musicVol", musicVol);
            sfxOn = prefs.getBoolean("sfxOn", sfxOn);
            sfxVol = prefs.getFloat("sfxVol", sfxVol);
            graphics = prefs.getInteger("graphics", graphics);
            sensitivity = prefs.getFloat("sensitivity", sensitivity);
            holdTime = prefs.getFloat("holdTime", holdTime);
            handRight = prefs.getBoolean("handRight", handRight);
            pipOn = prefs.getBoolean("pipOn", pipOn);
            pipSize = prefs.getInteger("pipSize", pipSize);
            fpsTarget = prefs.getInteger("fpsTarget", fpsTarget);
            fpsCounter = prefs.getBoolean("fpsCounter", fpsCounter);
            trackingLines = prefs.getBoolean("trackingLines", trackingLines);
        } catch (Throwable ignored) { /* in-memory defaults still work */ }
    }

    public void save() {
        if (prefs == null) return;
        prefs.putBoolean("musicOn", musicOn);
        prefs.putFloat("musicVol", musicVol);
        prefs.putBoolean("sfxOn", sfxOn);
        prefs.putFloat("sfxVol", sfxVol);
        prefs.putInteger("graphics", graphics);
        prefs.putFloat("sensitivity", sensitivity);
        prefs.putFloat("holdTime", holdTime);
        prefs.putBoolean("handRight", handRight);
        prefs.putBoolean("pipOn", pipOn);
        prefs.putInteger("pipSize", pipSize);
        prefs.putInteger("fpsTarget", fpsTarget);
        prefs.putBoolean("fpsCounter", fpsCounter);
        prefs.putBoolean("trackingLines", trackingLines);
        prefs.flush();
    }
}
