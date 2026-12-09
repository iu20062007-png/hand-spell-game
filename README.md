# «السحر الصغير» — Hand Spell Game

A native Android game: your real hand, seen by the front camera, casts
spells in a 3D meadow — grab and throw blocks, charge explosions, summon a
sun, call lightning, slice, raise a tornado and more. Hand tracking is
MediaPipe Hand Landmarker running natively on the phone (GPU/CPU), the
game is built on LibGDX — no browser, no WebView.

**Download the latest build:**
https://github.com/iu20062007-png/hand-spell-game/releases/download/game-latest/hand-spell-game-github.apk

## Build

Built automatically by GitHub Actions (`.github/workflows/build.yml`) on
every push to `main` and on manual dispatch; the APK is published to the
`game-latest` release above.

Locally (JDK 17 + Android SDK 34):

```
./gradlew :android:assembleDebug
```

## Layout

- `core/` — platform-free game code (`com.iu20062007.handspell.core`)
- `android/` — Android app: LibGDX backend glue, Camera2 + MediaPipe
  tracking, assets (Kenney CC0 models, textures, the game's own audio —
  see `android/src/main/assets/audio/CREDITS.txt`)
