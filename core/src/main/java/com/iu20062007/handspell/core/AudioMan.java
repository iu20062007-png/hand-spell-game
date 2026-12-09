package com.iu20062007.handspell.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.utils.ObjectMap;

/**
 * Music + SFX from the v3 OGG set (real recordings layered with synthesis;
 * see assets/audio/CREDITS.txt). Music streams via LibGDX Music; one-shots
 * and spell loops via Sound. Volumes follow Settings.
 */
public class AudioMan {
    private final Settings settings;
    private final ObjectMap<String, Sound> sfx = new ObjectMap<>();
    private final ObjectMap<String, Long> loops = new ObjectMap<>();
    private Music track, ambience;
    private String trackName = "";
    public boolean ready = false;

    private static final String[] SFX_FILES = {
        "explosion_big", "explosion_small", "lightning", "sun_rumble", "throw_whoosh",
        "sun_throw", "grab", "slice", "bolt", "shatter", "ice_cast", "ice_hit",
        "meteor_fall", "ui_click", "switch", "score", "win", "slash", "charge",
        "tornado", "gravity"
    };

    public AudioMan(Settings settings) { this.settings = settings; }

    public void load() {
        for (String name : SFX_FILES) {
            try { sfx.put(name, Gdx.audio.newSound(Gdx.files.internal("audio/" + name + ".ogg"))); }
            catch (Throwable t) { Gdx.app.error("AudioMan", "missing sfx " + name, t); }
        }
        ambience = loadMusic("audio/ambience.ogg");
        if (ambience != null) { ambience.setLooping(true); }
        ready = sfx.size > 0;
        setTrack("menu");
        applyVolumes();
    }

    private Music loadMusic(String path) {
        try { return Gdx.audio.newMusic(Gdx.files.internal(path)); }
        catch (Throwable t) { Gdx.app.error("AudioMan", "missing music " + path, t); return null; }
    }

    public void setTrack(String name) {
        if (name.equals(trackName)) { applyVolumes(); return; }
        if (track != null) { track.stop(); track.dispose(); track = null; }
        trackName = name;
        track = loadMusic("audio/theme_" + name + ".ogg");
        if (track != null) {
            track.setLooping(true);
            applyVolumes();
            if (settings.musicOn) track.play();
        }
        if (ambience != null) {
            if (settings.musicOn && !ambience.isPlaying()) ambience.play();
            else if (!settings.musicOn) ambience.pause();
        }
    }

    public void applyVolumes() {
        float mv = settings.musicOn ? settings.musicVol : 0f;
        if (track != null) {
            track.setVolume(mv);
            if (settings.musicOn && !track.isPlaying()) track.play();
            if (!settings.musicOn) track.pause();
        }
        if (ambience != null) {
            ambience.setVolume(mv * 0.55f);
            if (settings.musicOn && !ambience.isPlaying()) ambience.play();
            if (!settings.musicOn) ambience.pause();
        }
        float sv = settings.sfxOn ? settings.sfxVol : 0f;
        for (ObjectMap.Entry<String, Long> e : loops.entries()) {
            Sound s = sfx.get(e.key);
            if (s != null) s.setVolume(e.value, sv);
        }
    }

    public void play(String name) { play(name, 1f); }

    public void play(String name, float vol) {
        if (!settings.sfxOn) return;
        Sound s = sfx.get(name);
        if (s != null) s.play(vol * settings.sfxVol);
    }

    public void loopStart(String name, float vol) {
        if (loops.containsKey(name)) return;
        Sound s = sfx.get(name);
        if (s == null) return;
        long id = s.loop(settings.sfxOn ? vol * settings.sfxVol : 0f);
        loops.put(name, id);
    }

    public void loopStop(String name) {
        Long id = loops.remove(name);
        if (id != null) {
            Sound s = sfx.get(name);
            if (s != null) s.stop(id);
        }
    }

    public void explosion(float big) { play(big >= 0.8f ? "explosion_big" : "explosion_small", 1f); }

    public void dispose() {
        for (Sound s : sfx.values()) s.dispose();
        sfx.clear();
        if (track != null) track.dispose();
        if (ambience != null) ambience.dispose();
    }
}
