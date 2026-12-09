package com.iu20062007.handspell.core;

/** Latest camera frame as RGBA bytes (upright, mirrored selfie space),
 *  plus the staged-startup bridge (v4.1): the game boots to its menu with
 *  NO camera and NO landmarker; tracking starts only when the player
 *  enters the game, and any failure degrades to touch mode instead of
 *  killing the app. */
public interface FrameSource {
    byte[] rgba();
    int width();
    int height();
    long seq();
    /** Diagnostic line for the menu footer (delegate / camera status). */
    default String statusText() { return ""; }

    /** Core → platform: the player pressed «ابدأ اللعب» / challenge.
     *  Start the camera + landmarker pipeline now (async, never throws,
     *  no-op if already started). */
    default void requestTrackingStart() {}

    /** Platform → core: tracking could not be started (permission denied
     *  or landmarker init failed). The game continues in touch mode. */
    default boolean trackingFailed() { return false; }

    /** Append one line to the on-device diagnostics log (best effort,
     *  never throws). Lets a black-screen failure be diagnosed from the
     *  last stage line written before the process died. */
    default void diag(String line) {}
}
