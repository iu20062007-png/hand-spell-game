package com.iu20062007.handspell.core;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.PerspectiveCamera;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalLight;
import com.badlogic.gdx.graphics.g3d.environment.DirectionalShadowLight;
import com.badlogic.gdx.graphics.g3d.environment.PointLight;
import com.badlogic.gdx.graphics.g3d.utils.DefaultShaderProvider;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.collision.Ray;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.TimeUtils;

import java.util.concurrent.locks.LockSupport;

/**
 * «السحر الصغير» v4 — the native LibGDX game. Ports the v3 design:
 * decoupled landmark stream → interpolated in-game hand, 10 gesture
 * spells, AABB physics world with destructible towers/houses/trees,
 * challenge mode, full settings. Rendering goes through an offscreen
 * buffer at the graphics tier's scale, then UI at full resolution.
 */
public class HandSpellGame extends ApplicationAdapter {
    // platform bridges
    private final FrameSource frames;
    private final LandmarkStream stream;
    private final TextFactory texts;

    public Settings settings = new Settings();
    private AudioMan audio;
    private Physics physics;
    private World3D world;
    private Fx fx;
    private HandMath hand = new HandMath();
    private Ui ui;
    private SpriteBatch batch2d;
    private ModelBatch modelBatch;
    /** v4.5: dedicated depth-only batch for the shadow-map pass, using
     *  PackedDepthShader (material-blind packed depth — LibGDX's own
     *  DepthShaderProvider NPEs on this game's material set). Separate
     *  RenderContext/texture binder from the main batch, and the pass
     *  runs BEFORE the game FBO is bound. */
    private ModelBatch shadowBatch;
    private ShapeRenderer shapes3d;
    private PerspectiveCamera cam3d;
    private Environment env;
    private DirectionalShadowLight shadowLight;
    private DirectionalLight plainSun;
    private PointLight fxLight;
    private FrameBuffer fbo;
    private int fboW = 0, fboH = 0;

    // player rig
    final Vector3 playerPos = new Vector3(0, 2.3f, 10.5f);
    float viewYaw = 0, viewPitch = -0.03f;
    private final Vector3 basisRight = new Vector3(1, 0, 0), basisUp = new Vector3(0, 1, 0), basisFwd = new Vector3(0, 0, -1);
    private float shakeAmt = 0;
    private float menuAngle = 0;

    // screens
    static final int SCR_MENU = 0, SCR_PLAY = 1, SCR_SETTINGS = 2, SCR_PAUSE = 3, SCR_CHEND = 4;
    int screen = SCR_MENU;
    private int settingsReturn = SCR_MENU;

    // hand rendering
    private ModelInstance[] jointInst = new ModelInstance[21];
    private ModelInstance[] boneInst = new ModelInstance[HandMath.BONES.length];
    private ModelInstance palmInst;
    private final Array<Model> ownModels = new Array<>();

    // aim
    final Vector3 aimPoint = new Vector3(0, 1, -7);
    Physics.Body aimBody = null;
    private final Ray aimRay = new Ray();
    private final Vector3 tmpV = new Vector3(), tmpV2 = new Vector3(), tmpV3 = new Vector3();
    private final Matrix4 tmpM = new Matrix4();
    private final Quaternion tmpQ = new Quaternion();
    private final Color tmpC = new Color();

    // landmark sampling
    private final float[][] lmSample = new float[21][3];
    private final HandMath.Features features = new HandMath.Features();
    private boolean featuresValid = false;

    // preview (PiP)
    private Pixmap pipPixmap;
    private Texture pipTexture;
    private long pipSeq = -1;

    // spell state (port of the web S object)
    static class S {
        Physics.Body grabbed = null;
        float charge = 0; boolean charging = false; Vector3 chargePoint = new Vector3();
        float chargeRot = 0;
        ModelInstance sun = null; float sunSize = 0, sunHeld = 0;
        float boltCd = 0, sliceCd = 0, zeusCd = 0, switchCd = 0;
        float peaceTime = 0, threeTime = 0, pinchTime = 0; boolean wasPinch = false;
        float fistTime = 0;
        Vector3 vel = new Vector3(), tipVel = new Vector3();
        float pointHold = 0, iceCd = 0; int iceBarrage = 0; float iceTimer = 0;
        float meteorHold = 0, meteorCd = 0; int meteorRain = 0; float meteorTimer = 0; Vector3 meteorPoint = new Vector3();
        float slashCd = 0;
        final Array<float[]> circlePts = new Array<>(); // {x, z, tMs}
        Tornado tornado = null; float tornadoCd = 0, openRaiseTime = 0;
        GravWell gravWell = null; float gravCd = 0, gravFistTime = 0; boolean gravArmed = false;
        final Array<HistE> velHist = new Array<>(), tipHist = new Array<>();
        float openTime = 0;
    }
    static class HistE { long t; float x, y, z; HistE(long t, Vector3 v) { this.t = t; x = v.x; y = v.y; z = v.z; } }
    static class Tornado { Vector3 point = new Vector3(); float t; ModelInstance cone1, cone2; }
    static class GravWell { Vector3 point = new Vector3(); float t; ModelInstance core; }
    static class SlashFx { float t = 0; Vector3 c = new Vector3(), sx = new Vector3(), sy = new Vector3(); }
    final S S = new S();
    int spellIdx = 0;
    private SlashFx slashFx = null;
    private float fxLightI = 0;

    // projectiles
    static class Proj {
        ModelInstance inst; Vector3 vel = new Vector3(); int kind; float radius; boolean dead;
        // kind: 0 bolt, 1 ice, 2 meteor, 3 sun
    }
    private final Array<Proj> projectiles = new Array<>();
    private Model boltModel, iceModel, meteorModel, sunModel, tornadoConeModel, gravCoreModel;

    // challenge
    static class Ch { boolean active = false; int score = 0; float time = 0; final Array<Physics.Body> orbs = new Array<>(); }
    final Ch CH = new Ch();

    // ui feedback
    private String toastText = null; private float toastT = 0;
    private int hintSpell = -1; private float hintT = 0;
    private float fpsSmooth = 60;
    private long lastPaceNs = 0;
    private float stateT = 0;

    // v4.1 staged-boot state: create() is fully guarded — a failure in any
    // stage lands on an Arabic error screen (and in the diag file) instead
    // of killing the process before the first frame.
    private String bootStage = "بدء التشغيل";
    private boolean createFailed = false;
    private String createError = "";
    private boolean worldMinimal = false;
    // touch-mode casting: when set, computeAim() aims here instead of at
    // the (absent) hand — set only for the duration of one tap-cast.
    private final Vector3 touchAimVec = new Vector3();
    private Vector3 aimOverride = null;

    // smoke test hooks
    public boolean smokeMode = false, smokeDone = false, smokeFailed = false;
    public String smokeLog = "";
    private float smokeT = 0; private int smokeStage = 0;
    private boolean smokeTrackFail = false;
    private boolean smokeTouchChecked = false;

    public HandSpellGame(FrameSource frames, LandmarkStream stream, TextFactory texts) {
        this.frames = frames;
        this.stream = stream;
        this.texts = texts;
    }

    private SpellBook.Spell spell() { return SpellBook.SPELLS[spellIdx]; }
    static long nowMs() { return System.nanoTime() / 1000000L; }
    static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }
    static float rnd(float a, float b) { return MathUtils.random(a, b); }

    private void setStage(String stage) {
        bootStage = stage;
        try { frames.diag("core stage: " + stage); } catch (Throwable ignored) {}
    }

    @Override
    public void create() {
        smokeMode = System.getProperty("handspell.smoke") != null;
        smokeTrackFail = System.getProperty("handspell.smoke.trackfail") != null;
        // Minimal render kit first — if anything later fails, the error
        // screen still has something to draw with.
        try {
            batch2d = new SpriteBatch();
            shapes3d = new ShapeRenderer();
            ui = new Ui(batch2d, texts);
            cam3d = new PerspectiveCamera(67, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            cam3d.near = 0.1f; cam3d.far = 700;
        } catch (Throwable t) {
            createFailed = true;
            createError = String.valueOf(t);
            try { frames.diag("core create: render kit FAILED: " + t); } catch (Throwable ignored) {}
            return;
        }
        try {
            setStage("تحميل الإعدادات");
            settings.load();
            stream.wantRight = settings.handRight;
            setStage("تحميل الأصوات");
            audio = new AudioMan(settings);
            audio.load();
            setStage("تجهيز المؤثرات");
            fx = new Fx();
            fx.load();
            fx.particleMul = Settings.GFX_PARTICLES[settings.graphics];
            setStage("بناء العالم");
            physics = new Physics();
            world = new World3D();
            try {
                world.build(physics);
            } catch (Throwable w) {
                // Full world failed on this device — fall back to the
                // minimal world (terrain + clouds + box models) so the
                // game still opens and plays.
                try { frames.diag("core create: world build FAILED (" + w + ") — minimal world fallback"); } catch (Throwable ignored) {}
                worldMinimal = true;
                world = new World3D();
                world.buildMinimal(physics);
            }
            modelBatch = new ModelBatch(new DefaultShaderProvider());
            shadowBatch = new ModelBatch(PackedDepthShader.provider());
            buildHandMeshes();
            buildProjectileModels();
            applyGraphics();
            setSpell(0, true);
            setStage("القائمة جاهزة");
            if (smokeMode) smokeLog += "create ok; bodies=" + physics.bodies.size + " statics=" + world.staticCount() + "\n";
        } catch (Throwable t) {
            createFailed = true;
            createError = String.valueOf(t);
            try { frames.diag("core create: FAILED at stage '" + bootStage + "': " + t); } catch (Throwable ignored) {}
        }
    }

    private void buildHandMeshes() {
        Texture skin = new Texture(Gdx.files.internal("tex/skin_diffuse.png"));
        skin.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        Material skinMat = new Material(TextureAttribute.createDiffuse(skin));
        Material tipMat = new Material(TextureAttribute.createDiffuse(skin),
            ColorAttribute.createEmissive(0.45f, 0.28f, 0.75f, 1));
        ModelBuilder mb = new ModelBuilder();
        long attrs = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates;
        Model jointModel = mb.createSphere(2, 2, 2, 14, 10, skinMat, attrs);
        Model tipModel = mb.createSphere(2, 2, 2, 14, 10, tipMat, attrs);
        Model boneModel = mb.createCylinder(2, 1, 2, 10, skinMat, attrs);
        ownModels.add(jointModel); ownModels.add(tipModel); ownModels.add(boneModel);
        for (int i = 0; i < 21; i++) {
            boolean tip = i == 4 || i == 8 || i == 12 || i == 16 || i == 20;
            jointInst[i] = new ModelInstance(tip ? tipModel : jointModel);
        }
        for (int i = 0; i < boneInst.length; i++) boneInst[i] = new ModelInstance(boneModel);
        palmInst = new ModelInstance(jointModel);
    }

    private void buildProjectileModels() {
        ModelBuilder mb = new ModelBuilder();
        long attrs = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates;
        boltModel = mb.createSphere(2, 2, 2, 10, 8,
            new Material(ColorAttribute.createDiffuse(1, 0.25f, 0.3f, 1), ColorAttribute.createEmissive(0.9f, 0.1f, 0.15f, 1)), attrs);
        iceModel = mb.createSphere(2, 2, 2, 4, 3,
            new Material(ColorAttribute.createDiffuse(0.8f, 0.95f, 1f, 1), ColorAttribute.createEmissive(0.25f, 0.5f, 0.75f, 1)), attrs);
        Texture stone2 = new Texture(Gdx.files.internal("tex/stone2_diffuse.png"));
        meteorModel = mb.createSphere(2, 2, 2, 10, 8,
            new Material(TextureAttribute.createDiffuse(stone2), ColorAttribute.createEmissive(0.85f, 0.3f, 0.05f, 1)), attrs);
        sunModel = mb.createSphere(2, 2, 2, 18, 12,
            new Material(ColorAttribute.createDiffuse(1f, 0.6f, 0.1f, 1), ColorAttribute.createEmissive(1f, 0.55f, 0.08f, 1)), attrs);
        Material coneMat = new Material(ColorAttribute.createDiffuse(0.75f, 0.9f, 1f, 0.4f),
            new com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute(true, GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.4f),
            new com.badlogic.gdx.graphics.g3d.attributes.IntAttribute(com.badlogic.gdx.graphics.g3d.attributes.IntAttribute.CullFace, GL20.GL_NONE));
        tornadoConeModel = mb.createCone(5, 7.5f, 5, 14, coneMat, attrs);
        gravCoreModel = mb.createSphere(1, 1, 1, 16, 12,
            new Material(ColorAttribute.createDiffuse(0.04f, 0.02f, 0.1f, 1)), attrs);
        ownModels.add(boltModel); ownModels.add(iceModel); ownModels.add(meteorModel); ownModels.add(sunModel); ownModels.add(tornadoConeModel); ownModels.add(gravCoreModel);
    }

    /** (Re)build the environment for the current graphics tier. */
    void applyGraphics() {
        env = new Environment();
        env.set(new ColorAttribute(ColorAttribute.AmbientLight, 0.55f, 0.58f, 0.62f, 1));
        int tier = settings.graphics;
        int shadowSize = Settings.GFX_SHADOW[tier];
        if (shadowLight != null) { shadowLight.dispose(); shadowLight = null; }
        if (shadowSize > 0) {
            shadowLight = new DirectionalShadowLight(shadowSize, shadowSize, 60, 60, 1, 120);
            shadowLight.set(1f, 0.93f, 0.78f, -0.45f, -0.8f, -0.35f);
            env.add(shadowLight);
            env.shadowMap = shadowLight;
        } else {
            plainSun = new DirectionalLight().set(1f, 0.93f, 0.78f, -0.45f, -0.8f, -0.35f);
            env.add(plainSun);
        }
        // realistic tier: softer ambient, warmer sun
        if (tier == 3) {
            env.set(new ColorAttribute(ColorAttribute.AmbientLight, 0.48f, 0.5f, 0.55f, 1));
            if (shadowLight != null) shadowLight.setColor(1f, 0.88f, 0.68f, 1);
        }
        env.set(new ColorAttribute(ColorAttribute.Fog, 0.62f, 0.76f, 0.9f, 1));
        fxLight = new PointLight().set(1, 0.6f, 0.2f, 0, -10, 0, 0);
        env.add(fxLight);
        fx.particleMul = Settings.GFX_PARTICLES[tier];
        fboW = 0; // force FBO rebuild at the tier's scale
    }

    @Override
    public void resize(int w, int h) {
        if (cam3d != null) { cam3d.viewportWidth = w; cam3d.viewportHeight = h; }
        if (ui != null) ui.resize(w, h);
        fboW = 0;
    }

    private void ensureFbo() {
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        float scale = Settings.GFX_SCALE[settings.graphics];
        int tw = Math.max(320, Math.round(w * scale)), th = Math.max(240, Math.round(h * scale));
        if (fbo != null && tw == fboW && th == fboH) return;
        if (fbo != null) fbo.dispose();
        fbo = new FrameBuffer(Pixmap.Format.RGBA8888, tw, th, true);
        fboW = tw; fboH = th;
    }

    private void pace() {
        int target = settings.fpsTarget;
        if (target <= 0) { lastPaceNs = System.nanoTime(); return; }
        long frameNs = 1000000000L / target;
        long now = System.nanoTime();
        if (lastPaceNs != 0) {
            long remain = frameNs - (now - lastPaceNs);
            if (remain > 500000L) LockSupport.parkNanos(remain - 400000L);
        }
        lastPaceNs = System.nanoTime();
    }

    /** v4.1: shown when create() failed — the app stays alive and explains
     *  itself (Arabic) instead of dying to a black screen. */
    private void renderErrorScreen() {
        Gdx.gl.glClearColor(0.05f, 0.06f, 0.13f, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        if (ui == null || batch2d == null) return;
        ui.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
        float uiW = ui.width(), uiH = ui.height();
        ui.beginShapes();
        ui.panel(uiW / 2 - 430, uiH / 2 - 110, 860, 220);
        ui.endShapes();
        ui.beginBatch();
        ui.label("حدثت مشكلة أثناء بدء اللعبة", uiW / 2, uiH / 2 + 52, 40, 0xffff9d9d);
        ui.label("أغلق اللعبة وافتحها من جديد — وإذا تكررت المشكلة أخبرني", uiW / 2, uiH / 2 - 8, 26, 0xffdfe8ff);
        ui.label(createError, uiW / 2, uiH / 2 - 62, 18, 0xff9fb4d8);
        ui.endBatch();
    }

    @Override
    public void render() {
        if (createFailed) {
            if (smokeMode && !smokeDone) {
                smokeFailed = true;
                smokeLog += "FAIL: create failed: " + createError + "\n";
                smokeDone = true;
            }
            renderErrorScreen();
            return;
        }
        pace();
        float rawDt = Gdx.graphics.getDeltaTime();
        float dt = Math.min(rawDt, 0.05f);
        if (rawDt > 0) fpsSmooth = fpsSmooth * 0.95f + (1f / Math.max(rawDt, 0.001f)) * 0.05f;
        stateT += dt;
        long now = nowMs();

        if (smokeMode) runSmoke(dt);

        update(dt, now);
        ensureFbo();
        renderWorld(dt);
        renderOverlay2d(dt);
    }

    private void update(float dt, long now) {
        ui.beginFrame();
        HandMath.viewBasis(viewYaw, viewPitch, basisRight, basisUp, basisFwd);

        if (screen == SCR_MENU || screen == SCR_CHEND) {
            menuAngle += dt * 0.05f;
            float cx = MathUtils.sin(menuAngle) * 17, cz = -6 + MathUtils.cos(menuAngle) * 17;
            cam3d.position.set(cx, 7.5f, cz);
            cam3d.lookAt(0, 2.5f, -10);
            cam3d.up.set(0, 1, 0);
            cam3d.update();
        } else {
            // look drag
            if (screen == SCR_PLAY) {
                viewYaw -= ui.lookDX * 0.0042f;
                viewPitch = clamp(viewPitch + ui.lookDY * 0.0042f, -1.1f, 1.1f);
                stepMovement(dt);
            }
            HandMath.viewBasis(viewYaw, viewPitch, basisRight, basisUp, basisFwd);
            cam3d.position.set(playerPos);
            if (shakeAmt > 0.01f) {
                cam3d.position.x += rnd(-1, 1) * shakeAmt * 0.14f;
                cam3d.position.y += rnd(-1, 1) * shakeAmt * 0.14f;
                shakeAmt *= (float) Math.pow(0.0015f, dt); // fast decay
                if (shakeAmt < 0.01f) shakeAmt = 0;
            }
            cam3d.direction.set(basisFwd);
            cam3d.up.set(basisUp);
            cam3d.update();
        }

        if (screen == SCR_PLAY) {
            stepHand(dt, now);
            processGestures(dt);
            stepProjectiles(dt);
            stepSunFx(dt);
            stepTornado(dt);
            stepGravity(dt);
            stepChargeFx(dt);
            physics.step(dt, playerPos, now);
            processShatters();
            stepChallenge(dt);
        }
        world.update(dt);
        world.syncBodies();
        fx.update(dt);
        fxLightI = Math.max(0, fxLightI - dt * 320);
        if (fxLight != null) fxLight.intensity = fxLightI;
        if (toastT > 0) toastT -= dt;
        if (hintT > 0) hintT -= dt;
        // debris cleanup (7 s lifetime, cap the count)
        cleanupDebris(now);
    }

    private void stepMovement(float dt) {
        float jx = ui.joyX, jy = ui.joyY;
        if (jx == 0 && jy == 0) return;
        float sp = 6.5f;
        float fx = -MathUtils.sin(viewYaw), fz = -MathUtils.cos(viewYaw);
        float rx = MathUtils.cos(viewYaw), rz = -MathUtils.sin(viewYaw);
        playerPos.x += (fx * jy + rx * jx) * sp * dt;
        playerPos.z += (fz * jy + rz * jx) * sp * dt;
        float rr = (float) Math.hypot(playerPos.x, playerPos.z);
        if (rr > 105) { playerPos.x *= 105 / rr; playerPos.z *= 105 / rr; }
    }

    /** Sample the landmark stream (interpolated) and drive the in-game hand. */
    private void stepHand(float dt, long now) {
        long target = now - (long) stream.interpDelayMs();
        boolean ok = stream.sample(target, lmSample);
        if (ok) {
            HandMath.computeFeatures(lmSample, features);
            featuresValid = true;
            hand.applyLandmarks(lmSample, Math.max(dt, 0.001f), playerPos, basisRight, basisUp, basisFwd, settings.sensitivity, now);
        } else {
            featuresValid = false;
        }
        if (hand.present && now - hand.lastSeenMs > Math.max(350, stream.pushIntervalMs() * 2.5f)) {
            hand.present = false;
        }
    }

    private void shake(float v) { shakeAmt = Math.max(shakeAmt, v); }

    private void toast(String txt) { toastText = txt; toastT = 1.3f; }

    private void cleanupDebris(long now) {
        // iterate copy-free: mark old debris dead, then sweep
        int debris = 0;
        for (Physics.Body b : physics.bodies) if (b.kind == Physics.Kind.DEBRIS && !b.dead) debris++;
        for (int i = physics.bodies.size - 1; i >= 0; i--) {
            Physics.Body b = physics.bodies.get(i);
            if (b.kind == Physics.Kind.DEBRIS && (now - b.bornAtMs > 7000 || debris > 70)) {
                world.detachBody(b);
                physics.remove(b);
                debris--;
            }
        }
    }

    /* ============================== AIM ============================== */
    void computeAim() {
        if (aimOverride != null) {
            // touch-mode cast in progress: aim at the tapped point
            aimPoint.set(aimOverride);
            aimBody = nearestBody(aimPoint, 2.6f);
            return;
        }
        aimRay.origin.set(cam3d.position);
        tmpV.set(hand.anchor).sub(cam3d.position).nor();
        aimRay.direction.set(tmpV);
        pickAim(aimRay);
        if ("zeus".equals(spell().id)) aimPoint.x += MathUtils.sin(hand.roll) * 2.2f;
    }

    /** Aim along an arbitrary ray: nearest body hit, else ground/far point. */
    private void pickAim(Ray r) {
        Physics.Body best = null;
        float bestT = Float.MAX_VALUE;
        for (Physics.Body b : physics.bodies) {
            if (b.dead) continue;
            Float t = rayHitAABB(r, b);
            if (t != null && t < bestT) { bestT = t; best = b; }
        }
        if (best != null) {
            aimBody = best;
            aimPoint.set(r.origin).add(tmpV.set(r.direction).scl(bestT));
        } else {
            aimBody = null;
            if (r.direction.y < -0.02f) {
                float t = clamp(-r.origin.y / r.direction.y, 2, 40);
                aimPoint.set(r.origin).add(tmpV.set(r.direction).scl(t));
            } else {
                aimPoint.set(r.origin).add(tmpV.set(r.direction).scl(18));
            }
        }
    }

    private Physics.Body nearestBody(Vector3 point, float slack) {
        Physics.Body best = null;
        float bestD = Float.MAX_VALUE;
        for (Physics.Body b : physics.bodies) {
            if (b.dead) continue;
            float d = b.pos.dst(point) - Math.max(b.half.x, Math.max(b.half.y, b.half.z));
            if (d < slack && d < bestD) { bestD = d; best = b; }
        }
        return best;
    }

    /** Touch-mode aim: straight ahead from the camera. */
    private void computeTouchAim() {
        aimRay.origin.set(cam3d.position);
        aimRay.direction.set(basisFwd);
        pickAim(aimRay);
    }

    /* ============================== TOUCH-MODE CASTING (v4.1) ============================== */

    /**
     * Cast the selected spell at a world point — the touch/mouse fallback
     * used whenever no hand is being tracked (above all when tracking
     * failed to start and the game degraded to touch mode). Reuses the
     * exact gesture cast primitives via aimOverride.
     */
    void touchCastAt(Vector3 point) {
        aimOverride = touchAimVec.set(point);
        aimPoint.set(point);
        aimBody = nearestBody(point, 2.6f);
        try {
            switch (spell().id) {
                case "cleave":
                    if (aimBody != null && (aimBody.kind == Physics.Kind.BLOCK || aimBody.kind == Physics.Kind.HALF)) {
                        splitBody(aimBody, 'x', 2.8f);
                        audio.play("slice", 0.95f);
                    } else if (aimBody != null) {
                        aimBody.wake();
                        aimBody.damage(45);
                    }
                    break;
                case "explosion":
                    S.chargePoint.set(point);
                    S.charge = 0.85f;
                    detonate();
                    break;
                case "vermillion": {
                    tmpV.set(cam3d.position).add(tmpV2.set(basisFwd).scl(1.0f));
                    fireBolt(new Vector3(tmpV), tmpV2.set(point).sub(tmpV).nor());
                    break;
                }
                case "zenith":
                    spawnSun();
                    S.sunSize = 0.95f;
                    S.sun.transform.setToTranslation(tmpV.set(cam3d.position)
                        .add(tmpV2.set(basisFwd).scl(3)).add(tmpV3.set(basisUp).scl(0.8f)));
                    throwSun();
                    break;
                case "zeus":
                    castZeus();
                    break;
                case "ice":
                    S.iceBarrage = 10; S.iceTimer = 0; S.iceCd = 1.5f;
                    audio.play("ice_cast", 0.9f);
                    break;
                case "meteor":
                    S.meteorPoint.set(point); S.meteorRain = 5; S.meteorTimer = 0; S.meteorCd = 2.4f;
                    break;
                case "slash":
                    castSlash(new Vector3(point), new Vector3(basisRight.x, 0.2f, basisRight.z));
                    break;
                case "tornado":
                    castTornado(new Vector3(point));
                    break;
                case "gravity":
                    castGravity(new Vector3(point));
                    break;
                default:
                    break;
            }
        } finally {
            aimOverride = null;
        }
    }

    /** A clean tap (press + release, barely moved, not consumed by any
     *  button/joystick) while no hand is tracked = cast at the tap ray. */
    private void checkTapCast() {
        for (Ui.Ptr p : ui.ptrs) {
            if (p.justUp && !p.consumed
                    && Math.hypot(p.x - p.downX, p.y - p.downY) < 26
                    && com.badlogic.gdx.utils.TimeUtils.millis() - p.downT < 400) {
                Ray ray = cam3d.getPickRay(p.sx, p.sy, 0, 0, Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
                pickAim(ray);
                touchCastAt(new Vector3(aimPoint));
                return;
            }
        }
    }

    private Float rayHitAABB(Ray ray, Physics.Body b) {
        float minx = b.pos.x - b.half.x, maxx = b.pos.x + b.half.x;
        float miny = b.pos.y - b.half.y, maxy = b.pos.y + b.half.y;
        float minz = b.pos.z - b.half.z, maxz = b.pos.z + b.half.z;
        float tmin = 0, tmax = Float.MAX_VALUE;
        float[] o = {ray.origin.x, ray.origin.y, ray.origin.z};
        float[] d = {ray.direction.x, ray.direction.y, ray.direction.z};
        float[] mn = {minx, miny, minz}, mx = {maxx, maxy, maxz};
        for (int ax = 0; ax < 3; ax++) {
            if (Math.abs(d[ax]) < 1e-8f) { if (o[ax] < mn[ax] || o[ax] > mx[ax]) return null; }
            else {
                float t1 = (mn[ax] - o[ax]) / d[ax], t2 = (mx[ax] - o[ax]) / d[ax];
                if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
                tmin = Math.max(tmin, t1); tmax = Math.min(tmax, t2);
                if (tmin > tmax) return null;
            }
        }
        return tmin;
    }

    /* ============================== SPELL SWITCHING ============================== */
    void setSpell(int i, boolean silent) {
        spellIdx = ((i % SpellBook.SPELLS.length) + SpellBook.SPELLS.length) % SpellBook.SPELLS.length;
        cancelCharge();
        releaseGrab(false);
        fizzleSun();
        endTornado();
        if (S.gravWell != null) endGravity(false);
        S.circlePts.clear();
        S.gravArmed = false; S.gravFistTime = 0; S.openRaiseTime = 0;
        if (!silent) {
            audio.play("switch", 0.9f);
            toast(SpellBook.AR_NAMES[spellIdx]);
            hintSpell = spellIdx; hintT = 3f;
        }
    }

    /* ============================== FX HELPERS ============================== */
    void explosionFX(Vector3 center, float radius, float power, float dmg, float big) {
        physics.applyExplosion(center, radius, power, dmg);
        tmpV.set(center).sub(playerPos).nor();
        world.damageTrees(center, radius, dmg * 0.8f, tmpV);
        fx.shockwave(center, radius * 1.5f, 0xffc93a, 0.45f + 0.1f * big);
        fx.shockwave(center, radius * 0.9f, 0xff7a26, 0.32f);
        fx.spawn(Fx.Pool.FLAME, center, Math.round(46 * big), 0xff7a26, 0xffd23a, 1, 5 * big, 0.35f, 0.85f, 0, 2.1f, 2.2f);
        fx.spawn(Fx.Pool.GLOW, center, Math.round(40 * big), 0xff7a26, 0xffd23a, 2, 8 * big, 0.3f, 0.8f, -1, 1.5f, 2.5f);
        fx.spawn(Fx.Pool.SMOKE, center, Math.round(30 * big), 0x554a42, 0x8a7a6a, 1, 4, 0.7f, 1.4f, 2.5f, 2.4f, 0);
        fx.spawn(Fx.Pool.GLOW, center, Math.round(30 * big), 0xffe9a8, 0xffffff, 4, 11 * big, 0.15f, 0.4f, -4, 0.8f, 0);
        fxLight.position.set(center.x, center.y + 1, center.z);
        fxLight.color.set(1, 0.63f, 0.25f, 1);
        fxLightI = 260 * big;
        shake(clamp(0.22f * big + radius * 0.03f, 0.2f, 0.9f));
        audio.explosion(big);
    }

    void lightningStrike(Vector3 target, float durSec) {
        tmpV.set(target.x + rnd(-2, 2), target.y + 16, target.z + rnd(-2, 2));
        fx.lightning(tmpV, target, 0x9fdcff, durSec, true);
    }

    /* ============================== SHATTER / DEBRIS ============================== */
    private void processShatters() {
        for (int i = physics.bodies.size - 1; i >= 0; i--) {
            Physics.Body b = physics.bodies.get(i);
            if (b.pendingShatter && !b.dead) shatterBody(b);
        }
    }

    void shatterBody(Physics.Body b) {
        Vector3 pos = tmpV3.set(b.pos);
        if (b.kind == Physics.Kind.ORB) {
            fx.spawn(Fx.Pool.GLOW, pos, 42, 0xffd76a, 0xfff3b0, 2, 7, 0.3f, 0.7f, -2, 1.3f, 0);
            fx.spawn(Fx.Pool.FLAME, pos, 14, 0xffc93a, 0xfff3b0, 1, 3, 0.3f, 0.6f, 0, 1.4f, 0);
            onOrbDestroyed(b);
            world.detachBody(b);
            physics.remove(b);
            return;
        }
        fx.spawn(Fx.Pool.GLOW, pos, 26, 0xcfc8bb, b.color, 1.5f, 6, 0.3f, 0.8f, -9, 1f, 0);
        int n = b.kind == Physics.Kind.HALF ? 2 : 4;
        for (int k = 0; k < n; k++) {
            float s = rnd(0.18f, 0.34f);
            Physics.Body db = new Physics.Body();
            db.pos.set(pos.x + rnd(-0.3f, 0.3f), pos.y + rnd(0, 0.4f), pos.z + rnd(-0.3f, 0.3f));
            db.half.set(s / 2, s / 2, s / 2);
            db.hp = 9999; db.mass = 0.3f; db.kind = Physics.Kind.DEBRIS;
            db.mat = World3D.MAT_DEBRIS;
            db.vel.set(rnd(-3.4f, 3.4f), rnd(2, 6), rnd(-3.4f, 3.4f));
            db.angVel.set(rnd(-7, 7), rnd(-7, 7), rnd(-7, 7));
            db.bornAtMs = nowMs();
            physics.add(db);
            world.attachBody(db);
        }
        audio.play("shatter", 0.9f);
        world.detachBody(b);
        physics.remove(b);
    }

    /* ============================== CLEAVE ============================== */
    void tryGrab() {
        computeAim();
        Physics.Body best = null;
        float bestD = 2.4f;
        for (Physics.Body b : physics.bodies) {
            if (b.dead || b.grabbed || b.kind == Physics.Kind.DEBRIS || b.kind == Physics.Kind.ORB) continue;
            float d = b.pos.dst(aimPoint);
            if (d < bestD + Math.max(b.half.x, b.half.z)) { bestD = d; best = b; }
        }
        if (best != null) {
            S.grabbed = best; best.grabbed = true; best.wake();
            audio.play("grab", 0.95f);
            fx.spawn(Fx.Pool.GLOW, best.pos, 10, spell().color, spell().color, 0.5f, 2, 0.2f, 0.45f, 0, 0.9f, 0);
        }
    }

    void releaseGrab(boolean throwIt) {
        Physics.Body b = S.grabbed;
        if (b == null) return;
        b.grabbed = false; S.grabbed = null;
        if (throwIt) {
            b.vel.set(S.vel).scl(1.35f);
            b.vel.y += 1.2f;
            b.angVel.set(rnd(-3, 3), rnd(-3, 3), rnd(-3, 3));
            if (S.vel.len() > 2.5f) audio.play("throw_whoosh", 0.9f);
        }
    }

    void stepGrab(float dt) {
        Physics.Body b = S.grabbed;
        if (b == null) return;
        tmpV.set(hand.anchor).add(tmpV2.set(basisFwd).scl(1.1f)).add(tmpV3.set(basisUp).scl(0.25f));
        tmpV.sub(b.pos);
        b.vel.set(tmpV).scl(9);
        if (b.vel.len() > 16) b.vel.setLength(16);
        b.pos.add(tmpV2.set(b.vel).scl(dt));
        b.vel.scl(0.6f);
    }

    void trySlice() {
        if (S.sliceCd > 0) return;
        computeAim();
        Physics.Body best = null;
        float bestD = 2.6f;
        for (Physics.Body b : physics.bodies) {
            if (b.dead || b.kind != Physics.Kind.BLOCK) continue;
            float d = b.pos.dst(aimPoint);
            if (d < bestD) { bestD = d; best = b; }
        }
        if (best == null) return;
        S.sliceCd = 0.3f;
        boolean horizontal = Math.abs(S.vel.x) >= Math.abs(S.vel.y);
        splitBody(best, horizontal ? 'x' : 'y', 2.6f);
        audio.play("slice", 0.95f);
    }

    /** Split a block into two halves along axis ('x' = left/right, 'y' = top/bottom). */
    void splitBody(Physics.Body best, char axis, float kick) {
        float hp = (float) Math.ceil(best.hp / 2f);
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            Physics.Body nb = new Physics.Body();
            nb.pos.set(best.pos);
            nb.half.set(best.half);
            if (axis == 'x') { nb.half.x *= 0.5f; nb.pos.x += sgn * best.half.x * 0.52f; }
            else { nb.half.y *= 0.5f; nb.pos.y += sgn * best.half.y * 0.52f; }
            nb.hp = hp; nb.mass = best.mass / 2; nb.kind = Physics.Kind.HALF;
            nb.mat = best.mat; nb.color = best.color;
            nb.vel.set(best.vel);
            if (axis == 'x') nb.vel.x += sgn * kick; else nb.vel.y += sgn * (kick * 0.65f);
            nb.vel.add(tmpV.set(S.vel).scl(0.25f));
            nb.angVel.set(rnd(-3, 3), rnd(-3, 3), rnd(-3, 3));
            nb.rx = best.rx; nb.ry = best.ry; nb.rz = best.rz;
            physics.add(nb);
            world.attachBody(nb);
        }
        fx.spawn(Fx.Pool.GLOW, best.pos, 20, 0xd8d2c4, spell().color, 1.5f, 5, 0.25f, 0.6f, -6, 1f, 0);
        world.detachBody(best);
        physics.remove(best);
    }

    /* ============================== EXPLOSION SPELL ============================== */
    void startCharge() {
        S.charging = true; S.charge = 0;
        computeAim(); S.chargePoint.set(aimPoint);
        audio.loopStart("charge", 0.85f);
    }

    void cancelCharge() {
        if (!S.charging) return;
        S.charging = false; S.charge = 0;
        audio.loopStop("charge");
    }

    void detonate() {
        float p = clamp(S.charge, 0.3f, 1f);
        Vector3 c = new Vector3(S.chargePoint);
        cancelCharge();
        explosionFX(c, 2.6f + 3.6f * p, 7 + 8 * p, 55 * p, 0.7f + 0.9f * p);
    }

    void stepChargeFx(float dt) {
        if (!S.charging) return;
        S.charge = clamp(S.charge + dt / (1.15f * settings.holdTime), 0, 1);
        computeAim();
        S.chargePoint.lerp(aimPoint, 0.12f);
        S.chargeRot += dt * 2;
        fxLight.position.set(S.chargePoint.x, S.chargePoint.y + 0.8f, S.chargePoint.z);
        fxLight.color.set(1, 0.55f, 0.23f, 1);
        fxLightI = 40 + S.charge * 150;
        if (MathUtils.random() < 0.5f) {
            fx.spawn(Fx.Pool.GLOW, S.chargePoint, 2, 0xff8c3a, 0xffd23a, 1, 3, 0.25f, 0.5f, 3, 1f, 0);
        }
    }

    /* ============================== ZENITH ============================== */
    void spawnSun() {
        S.sun = new ModelInstance(sunModel);
        S.sunSize = 0.3f; S.sunHeld = 0;
        audio.loopStart("sun_rumble", 0.75f);
    }

    void fizzleSun() {
        if (S.sun == null) return;
        S.sun.transform.getTranslation(tmpV);
        fx.spawn(Fx.Pool.GLOW, tmpV, 16, 0xffd23a, 0xffd23a, 0.5f, 2, 0.3f, 0.6f, 0, 1f, 0);
        S.sun = null;
        audio.loopStop("sun_rumble");
    }

    void throwSun() {
        if (S.sun == null) return;
        computeAim();
        // sun world position = its instance translation
        S.sun.transform.getTranslation(tmpV);
        Vector3 from = new Vector3(tmpV);
        tmpV2.set(aimPoint).sub(from);
        tmpV2.y += tmpV2.len() * 0.12f;
        tmpV2.nor();
        float speed = 15 + S.sunSize * 7;
        Proj p = new Proj();
        p.inst = S.sun; p.kind = 3; p.radius = 0.8f;
        p.vel.set(tmpV2).scl(speed);
        projectiles.add(p);
        S.sun = null;
        audio.loopStop("sun_rumble");
        audio.play("sun_throw", 0.9f);
        audio.play("throw_whoosh", 0.8f);
        toast("ZENITH!");
    }

    void stepSunFx(float dt) {
        if (S.sun == null) return;
        tmpV.set(hand.anchor);
        tmpV.y += 1.05f;
        tmpV.add(tmpV2.set(basisFwd).scl(0.4f));
        S.sun.transform.getTranslation(tmpV2);
        tmpV2.lerp(tmpV, 0.35f);
        S.sunSize = Math.min(1.25f, S.sunSize + dt * 0.30f);
        float sc = S.sunSize / 0.3f;
        S.sun.transform.setToTranslation(tmpV2);
        S.sun.transform.scale(sc, sc, sc);
        S.sun.transform.rotate(0, 1, 0, dt * 85);
        fx.spawnOne(Fx.Pool.GLOW, tmpV2, 0xff9d2b, 2.6f * sc * 0.55f, 0.12f);
        fx.spawnOne(Fx.Pool.FLAME, tmpV2, 0xff7a26, 1.7f * sc * 0.55f, 0.12f);
        fxLight.position.set(tmpV2);
        fxLight.color.set(1, 0.65f, 0.17f, 1);
        fxLightI = 55 + S.sunSize * 60;
        if (MathUtils.random() < 0.75f) fx.spawn(Fx.Pool.GLOW, tmpV2, 2, 0xffa62b, 0xffe9a8, 0.4f, 1.4f, 0.3f, 0.55f, 2.2f, 1.4f, 0);
        if (MathUtils.random() < 0.5f) fx.spawn(Fx.Pool.FLAME, tmpV2, 2, 0xff8c26, 0xffd23a, 0.3f, 1.0f, 0.25f, 0.5f, 0, 1.6f, 0);
    }

    /* ============================== ZEUS ============================== */
    void castZeus() {
        if (S.zeusCd > 0) return;
        S.zeusCd = 0.45f;
        computeAim();
        Vector3 target = new Vector3(aimPoint.x, aimPoint.y + 0.4f, aimPoint.z);
        lightningStrike(target, 0.19f);
        lightningStrike(target, 0.13f);
        audio.play("lightning", 1f);
        shake(0.3f);
        fxLight.position.set(target.x, target.y + 2, target.z);
        fxLight.color.set(0.62f, 0.86f, 1, 1);
        fxLightI = 200;
        // chain damage: up to 4 nearest bodies within 5.2
        Array<Physics.Body> victims = new Array<>();
        for (Physics.Body b : physics.bodies) {
            if (b.dead || b.floating) continue;
            if (b.pos.dst(aimPoint) < 5.2f) victims.add(b);
        }
        victims.sort((a, b) -> Float.compare(a.pos.dst(aimPoint), b.pos.dst(aimPoint)));
        int n = Math.min(4, victims.size);
        for (int i = 0; i < n; i++) {
            Physics.Body b = victims.get(i);
            tmpV.set(b.pos); tmpV.y += b.half.y;
            fx.lightning(tmpV2.set(tmpV.x, tmpV.y + 9, tmpV.z), tmpV, 0x9fdcff, 0.11f, false);
            b.wake();
            b.vel.y += 2.4f; b.vel.x += rnd(-1.4f, 1.4f); b.vel.z += rnd(-1.4f, 1.4f);
            b.damage(i == 0 ? 26 : 13);
        }
        if (aimBody != null && !aimBody.dead) aimBody.vel.y += 2.5f;
        tmpV.set(aimPoint);
        world.damageTrees(tmpV, 3.5f, 20, tmpV2.set(0, 0, 1));
    }

    /* ============================== SLASH ============================== */
    int castSlash(Vector3 point, Vector3 dirWorld) {
        if (S.slashCd > 0) return 0;
        S.slashCd = 0.38f;
        char axis = Math.abs(dirWorld.x) >= Math.abs(dirWorld.y) ? 'y' : 'x';
        int cut = 0;
        // snapshot: splitting mutates the body list
        Array<Physics.Body> snapshot = new Array<>();
        for (Physics.Body b : physics.bodies) snapshot.add(b);
        for (Physics.Body b : snapshot) {
            if (b.dead) continue;
            float d = b.pos.dst(point);
            float reach = 3.3f + Math.max(b.half.x, Math.max(b.half.y, b.half.z));
            if (d > reach) continue;
            if (b.kind == Physics.Kind.BLOCK || b.kind == Physics.Kind.HALF) {
                splitBody(b, axis, 2.8f);
                cut++;
                if (cut >= 5) break;
            } else if (b.kind == Physics.Kind.HOUSEPART || b.kind == Physics.Kind.PROP) {
                b.damage(70);
                cut++;
            }
        }
        int trees = world.slashTrees(point, 3.3f, dirWorld);
        cut += trees;
        // glowing slash plane visual
        slashFx = new SlashFx();
        slashFx.c.set(point);
        slashFx.sx.set(dirWorld); slashFx.sx.y *= 0.9f; slashFx.sx.nor();
        tmpV.set(basisFwd);
        slashFx.sy.set(tmpV).crs(slashFx.sx).nor();
        fx.spawn(Fx.Pool.GLOW, point, 18, 0x4dffdb, 0xffffff, 1.5f, 5, 0.2f, 0.45f, 0, 1f, 0);
        audio.play("slash", 0.95f);
        if (cut > 0) shake(0.14f);
        return cut;
    }

    /* ============================== TORNADO ============================== */
    void castTornado(Vector3 point) {
        if (S.tornado != null || S.tornadoCd > 0) return;
        S.tornadoCd = 6;
        Tornado t = new Tornado();
        t.point.set(point.x, 0, point.z);
        t.t = 5f;
        t.cone1 = new ModelInstance(tornadoConeModel);
        t.cone2 = new ModelInstance(tornadoConeModel);
        S.tornado = t;
        audio.loopStart("tornado", 0.9f);
        toast("TORNADO!");
    }

    void endTornado() {
        if (S.tornado == null) return;
        S.tornado = null;
        audio.loopStop("tornado");
    }

    void stepTornado(float dt) {
        S.tornadoCd -= dt;
        Tornado T = S.tornado;
        if (T == null) return;
        T.t -= dt;
        if (T.t <= 0) { endTornado(); return; }
        float fade = clamp(T.t / 0.8f, 0, 1) * clamp((5f - T.t) / 0.5f, 0, 1);
        T.cone1.transform.setToTranslation(T.point.x, 3.75f, T.point.z);
        T.cone1.transform.rotate(0, 1, 0, stateT * 430);
        T.cone1.transform.scale(1, 1, 1);
        T.cone2.transform.setToTranslation(T.point.x, 3.2f, T.point.z);
        T.cone2.transform.rotate(0, 1, 0, -stateT * 580);
        T.cone2.transform.scale(0.6f, 0.85f, 0.6f);
        if (MathUtils.random() < 0.85f) {
            float a = rnd(0, MathUtils.PI2), rr = rnd(0.6f, 2.4f);
            tmpV.set(T.point.x + MathUtils.cos(a) * rr, rnd(0.2f, 1.2f), T.point.z + MathUtils.sin(a) * rr);
            fx.spawn(Fx.Pool.GLOW, tmpV, 2, 0xcfeeff, 0x9fe870, 0.2f, 0.8f, 0.4f, 0.8f, 4.5f, 1f, 0);
        }
        for (Physics.Body b : physics.bodies) {
            if (b.dead || b.grabbed || b.floating) continue;
            float dx = b.pos.x - T.point.x, dz = b.pos.z - T.point.z;
            float d2 = dx * dx + dz * dz;
            if (d2 > 36) continue;
            float d = (float) Math.sqrt(d2);
            if (d < 0.001f) d = 0.001f;
            float pull = (1 - d / 6.5f) * fade;
            if (pull <= 0) continue;
            b.wake();
            float tx = -dz / d, tz = dx / d;
            float spin = 7.5f * pull + 1.5f;
            b.vel.x = MathUtils.lerp(b.vel.x, tx * spin - (dx / d) * 1.6f * pull, dt * 5);
            b.vel.z = MathUtils.lerp(b.vel.z, tz * spin - (dz / d) * 1.6f * pull, dt * 5);
            b.vel.y = MathUtils.lerp(b.vel.y, 5.2f * pull + 0.6f, dt * 4);
            if (b.flungAt && b.pos.y < 3) b.flungAt = false; // landed: can be flung again
            if (b.pos.y > 6.4f && !b.flungAt) {
                b.flungAt = true;
                b.vel.x += (dx / d) * 7 + rnd(-2, 2); b.vel.z += (dz / d) * 7 + rnd(-2, 2); b.vel.y += 2.5f;
                b.angVel.set(rnd(-6, 6), rnd(-6, 6), rnd(-6, 6));
                b.damage(7);
            }
        }
    }

    /* ============================== GRAVITY WELL ============================== */
    void castGravity(Vector3 point) {
        if (S.gravWell != null || S.gravCd > 0) return;
        S.gravCd = 6;
        GravWell G = new GravWell();
        G.point.set(point);
        G.point.y = Math.max(1.1f, point.y);
        G.t = 4.5f;
        G.core = new ModelInstance(gravCoreModel);
        G.core.transform.setToTranslation(G.point);
        S.gravWell = G;
        audio.loopStart("gravity", 0.85f);
        toast("GRAVITY WELL!");
    }

    void endGravity(boolean burst) {
        GravWell G = S.gravWell;
        if (G == null) return;
        S.gravWell = null;
        audio.loopStop("gravity");
        if (burst) {
            physics.applyExplosion(G.point, 5.5f, 8.5f, 18);
            fx.spawn(Fx.Pool.GLOW, G.point, 40, 0xc05aff, 0xffffff, 3, 9, 0.25f, 0.6f, 0, 1.2f, 0);
            fxLight.position.set(G.point);
            fxLight.color.set(0.75f, 0.35f, 1, 1);
            fxLightI = 160;
            shake(0.25f);
        }
    }

    void stepGravity(float dt) {
        S.gravCd -= dt;
        GravWell G = S.gravWell;
        if (G == null) return;
        G.t -= dt;
        if (G.t <= 0) { endGravity(true); return; }
        G.core.transform.setToTranslation(G.point.x, G.point.y + MathUtils.sin(stateT * 2) * 0.15f, G.point.z);
        fxLight.position.set(G.point);
        fxLight.color.set(0.63f, 0.3f, 1, 1);
        fxLightI = 70;
        if (MathUtils.random() < 0.7f) {
            float a = rnd(0, MathUtils.PI2), rr = rnd(2.5f, 5);
            tmpV.set(G.point.x + MathUtils.cos(a) * rr, G.point.y + rnd(-1, 1.5f), G.point.z + MathUtils.sin(a) * rr);
            fx.spawn(Fx.Pool.GLOW, tmpV, 1, 0xc05aff, 0xc05aff, 0.1f, 0.4f, 0.3f, 0.5f, 0, 1f, 0);
        }
        for (Physics.Body b : physics.bodies) {
            if (b.dead || b.grabbed || b.floating) continue;
            float dx = G.point.x - b.pos.x, dy = G.point.y - b.pos.y, dz = G.point.z - b.pos.z;
            float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d > 8.5f) continue;
            if (d < 0.001f) d = 0.001f;
            b.wake();
            float pull = 30 * (1 - d / 9) / Math.max(1, b.mass);
            b.vel.x += (dx / d) * pull * dt; b.vel.y += (dy / d) * pull * dt; b.vel.z += (dz / d) * pull * dt;
            b.vel.x += (-dz / d) * 9.6f * dt; b.vel.z += (dx / d) * 9.6f * dt;
            if (d < 1.6f) b.vel.scl(1 - dt * 2.2f);
        }
    }

    /* ============================== PROJECTILES ============================== */
    void fireBolt(Vector3 from, Vector3 dir) {
        Proj p = new Proj();
        p.inst = new ModelInstance(boltModel);
        p.inst.transform.setToTranslation(from);
        p.inst.transform.scale(0.17f, 0.17f, 0.17f);
        p.vel.set(dir).scl(30);
        p.kind = 0; p.radius = 0.3f;
        projectiles.add(p);
        audio.play("bolt", 0.9f);
    }

    void fireIceShard(Vector3 from, Vector3 dir) {
        Proj p = new Proj();
        p.inst = new ModelInstance(iceModel);
        p.inst.transform.setToTranslation(from);
        // orient the elongated Y axis along dir, then scale (T*R*S)
        p.inst.transform.rotate(tmpQ.setFromCross(tmpV2.set(0, 1, 0), tmpV3.set(dir).nor()));
        p.inst.transform.scale(0.14f, 0.42f, 0.14f);
        p.vel.set(dir).scl(36);
        p.kind = 1; p.radius = 0.26f;
        projectiles.add(p);
    }

    void fireMeteor(Vector3 target) {
        Proj p = new Proj();
        p.inst = new ModelInstance(meteorModel);
        Vector3 from = new Vector3(target.x + rnd(-3.5f, 3.5f), target.y + 17, target.z + rnd(-3.5f, 3.5f) + 4);
        p.inst.transform.setToTranslation(from);
        p.inst.transform.scale(0.42f, 0.42f, 0.42f);
        p.vel.set(target).sub(from).nor().scl(27);
        p.kind = 2; p.radius = 0.55f;
        projectiles.add(p);
        audio.play("meteor_fall", 0.85f);
    }

    void stepProjectiles(float dt) {
        for (int i = projectiles.size - 1; i >= 0; i--) {
            Proj p = projectiles.get(i);
            if (p.dead) { projectiles.removeIndex(i); continue; }
            if (p.kind == 3) p.vel.y += Physics.GRAV * 0.35f * dt;
            p.inst.transform.getTranslation(tmpV);
            tmpV.add(tmpV2.set(p.vel).scl(dt));
            p.inst.transform.setTranslation(tmpV);
            if (p.kind == 0) fx.spawn(Fx.Pool.GLOW, tmpV, 2, 0xff3b4e, 0xff8c5a, 0.2f, 0.8f, 0.2f, 0.4f, 0, 0.9f, 0);
            if (p.kind == 3) {
                fx.spawn(Fx.Pool.GLOW, tmpV, 2, 0xffa62b, 0xffd23a, 0.5f, 1.6f, 0.3f, 0.6f, 1.5f, 1.6f, 0);
                fx.spawn(Fx.Pool.FLAME, tmpV, 3, 0xff9d2b, 0xffd23a, 0.3f, 1.2f, 0.25f, 0.5f, 0, 1.8f, 0);
                fx.spawnOne(Fx.Pool.GLOW, tmpV, 0xff9d2b, 1.6f, 0.1f);
            }
            if (p.kind == 2) {
                fx.spawn(Fx.Pool.FLAME, tmpV, 5, 0xff7a26, 0xffc93a, 0.3f, 1.6f, 0.35f, 0.7f, 0, 2.3f, 0);
                fx.spawn(Fx.Pool.SMOKE, tmpV, 2, 0x554a42, 0x8a7a6a, 0.2f, 0.7f, 0.5f, 1.0f, 0.5f, 2.2f, 0);
                p.inst.transform.rotate(1, 0, 0, dt * 340);
            }
            if (p.kind == 1) fx.spawn(Fx.Pool.SNOW, tmpV, 1, 0xbfefff, 0xffffff, 0.2f, 0.7f, 0.15f, 0.35f, 0, 0.8f, 0);
            Vector3 pos = tmpV;
            boolean hit = pos.y <= (p.kind == 3 ? 0.8f : p.kind == 2 ? 0.45f : 0.12f);
            Physics.Body hitBody = null;
            if (!hit) {
                for (Physics.Body b : physics.bodies) {
                    if (b.dead) continue;
                    if (Math.abs(pos.x - b.pos.x) < b.half.x + p.radius &&
                        Math.abs(pos.y - b.pos.y) < b.half.y + p.radius &&
                        Math.abs(pos.z - b.pos.z) < b.half.z + p.radius) { hit = true; hitBody = b; break; }
                }
            }
            if (hit || pos.len() > 90) {
                p.dead = true;
                projectiles.removeIndex(i);
                Vector3 hp = new Vector3(pos);
                if (p.kind == 1) {
                    fx.spawn(Fx.Pool.SNOW, hp, 12, 0xbfefff, 0xffffff, 1.5f, 5, 0.2f, 0.45f, -4, 0.9f, 0);
                    if (hitBody != null) { hitBody.vel.scl(0.35f); hitBody.wake(); hitBody.damage(9); }
                    audio.play("ice_hit", 0.8f);
                } else if (p.kind == 2) {
                    hp.y = Math.max(0.5f, hp.y);
                    explosionFX(hp, 3.8f, 10.5f, 48, 1.05f);
                } else if (p.kind == 0) {
                    fx.spawn(Fx.Pool.GLOW, hp, 20, 0xff3b4e, 0xffd23a, 2, 7, 0.2f, 0.5f, -3, 1f, 0);
                    if (hitBody != null) { hitBody.vel.add(tmpV2.set(p.vel).scl(0.06f)); hitBody.damage(16); }
                    fxLight.position.set(hp); fxLight.color.set(1, 0.29f, 0.33f, 1); fxLightI = 90;
                    audio.explosion(0.45f);
                    shake(0.12f);
                } else if (p.kind == 3) {
                    hp.y = Math.max(0.6f, hp.y);
                    explosionFX(hp, 9.5f, 17, 85, 2.1f);
                }
            }
        }
    }

    /* ============================== GESTURE LOOP ============================== */
    void processGestures(float dt) {
        long now = nowMs();
        if (hand.present) {
            S.velHist.add(new HistE(now, hand.anchor));
            S.tipHist.add(new HistE(now, hand.world[8]));
            if (S.velHist.size > 8) S.velHist.removeIndex(0);
            if (S.tipHist.size > 8) S.tipHist.removeIndex(0);
            winVel(S.velHist, S.vel, now);
            winVel(S.tipHist, S.tipVel, now);
        } else {
            S.vel.scl(0.8f); S.tipVel.scl(0.8f);
        }
        S.boltCd -= dt; S.sliceCd -= dt; S.zeusCd -= dt; S.switchCd -= dt;
        S.iceCd -= dt; S.meteorCd -= dt; S.slashCd -= dt;
        // ICE barrage + METEOR rain schedulers
        if (S.iceBarrage > 0) {
            S.iceTimer -= dt;
            if (S.iceTimer <= 0) {
                if (hand.present) {
                    computeAim();
                    tmpV.set(hand.world[8]);
                    tmpV2.set(aimPoint).sub(tmpV);
                    tmpV2.x += rnd(-0.05f, 0.05f); tmpV2.y += rnd(-0.03f, 0.05f); tmpV2.nor();
                    fireIceShard(new Vector3(tmpV), new Vector3(tmpV2));
                } else {
                    // touch mode: shards fly from the camera toward its aim
                    computeTouchAim();
                    tmpV.set(cam3d.position).add(tmpV2.set(basisFwd).scl(1.2f));
                    tmpV.y += 0.1f;
                    tmpV2.set(aimPoint).sub(tmpV);
                    tmpV2.x += rnd(-0.05f, 0.05f); tmpV2.y += rnd(-0.03f, 0.05f); tmpV2.nor();
                    fireIceShard(new Vector3(tmpV), new Vector3(tmpV2));
                }
                S.iceBarrage--; S.iceTimer = 0.055f;
            }
        }
        if (S.meteorRain > 0) {
            S.meteorTimer -= dt;
            if (S.meteorTimer <= 0) {
                fireMeteor(S.meteorPoint);
                S.meteorRain--; S.meteorTimer = 0.34f;
            }
        }
        if (!hand.present || !featuresValid) {
            if (S.charging) cancelCharge();
            if (S.grabbed != null) releaseGrab(false);
            S.peaceTime = S.threeTime = 0;
            return;
        }
        HandMath.Features f = features;
        float speed = S.vel.len();
        float holdMul = settings.holdTime;
        // spell switching (all spells)
        if (f.isPeace && S.grabbed == null) {
            S.peaceTime += dt;
            if (S.peaceTime > 0.55f * holdMul && S.switchCd <= 0) { setSpell(spellIdx + 1, false); S.switchCd = 0.9f; S.peaceTime = 0; return; }
        } else S.peaceTime = 0;
        if (f.isThree && S.grabbed == null) {
            S.threeTime += dt;
            if (S.threeTime > 0.55f * holdMul && S.switchCd <= 0) { setSpell(spellIdx - 1, false); S.switchCd = 0.9f; S.threeTime = 0; return; }
        } else S.threeTime = 0;

        String id = spell().id;
        switch (id) {
            case "cleave": {
                if (f.isPinch && !S.wasPinch && S.grabbed == null) tryGrab();
                if (!f.isPinch && S.wasPinch && S.grabbed != null) releaseGrab(true);
                if (S.grabbed == null && speed > 2.7f && (f.isOpen || f.isPoint)) trySlice();
                stepGrab(dt);
                break;
            }
            case "explosion": {
                if (f.isFist) {
                    S.fistTime += dt;
                    if (!S.charging && S.fistTime > 0.12f) startCharge();
                } else S.fistTime = 0;
                if (S.charging) {
                    if (f.isOpen) { detonate(); return; }
                    if (!f.isFist && !f.isOpen) cancelCharge();
                }
                break;
            }
            case "vermillion": {
                if (f.isPoint && S.boltCd <= 0) {
                    boolean thrust = S.tipVel.z < -2.1f || speed > 2.6f;
                    if (thrust) {
                        computeAim();
                        tmpV.set(hand.world[8]);
                        tmpV2.set(aimPoint).sub(tmpV).nor();
                        fireBolt(new Vector3(tmpV), new Vector3(tmpV2));
                        S.boltCd = 0.24f;
                    }
                }
                break;
            }
            case "zenith": {
                if (S.sun == null) {
                    if (f.isOpen && f.raised) {
                        S.sunHeld += dt;
                        if (S.sunHeld > 0.7f * holdMul) { spawnSun(); S.sunHeld = 0; }
                    } else S.sunHeld = 0;
                } else {
                    if (speed > 3.1f) { throwSun(); return; }
                    if (!f.isOpen && !f.isPoint) { fizzleSun(); return; }
                }
                break;
            }
            case "zeus": {
                if (f.isPinch && !S.wasPinch) S.pinchTime = 0;
                if (f.isPinch) S.pinchTime += dt;
                if (!f.isPinch && S.wasPinch && S.pinchTime > 0 && S.pinchTime < 0.28f) castZeus();
                if ((f.isPoint || f.isOpen) && speed > 3.2f) castZeus();
                break;
            }
            case "ice": {
                if (f.isPoint && speed < 1.6f) {
                    S.pointHold += dt;
                    if (S.pointHold > 0.45f * holdMul && S.iceCd <= 0) {
                        S.iceBarrage = 10; S.iceTimer = 0; S.iceCd = 1.5f; S.pointHold = 0;
                        audio.play("ice_cast", 0.95f);
                    }
                } else S.pointHold = 0;
                break;
            }
            case "meteor": {
                if (f.isFist && f.raised) {
                    S.meteorHold += dt;
                    if (S.meteorHold > 0.6f * holdMul && S.meteorCd <= 0) {
                        computeAim();
                        S.meteorPoint.set(aimPoint);
                        S.meteorRain = 5; S.meteorTimer = 0; S.meteorCd = 2.4f; S.meteorHold = 0;
                        toast("METEOR RAIN!");
                    }
                } else S.meteorHold = 0;
                break;
            }
            case "slash": {
                float tipSpeed = S.tipVel.len();
                if ((f.isPoint || f.isOpen) && tipSpeed > 6.2f && S.slashCd <= 0) {
                    computeAim();
                    castSlash(new Vector3(aimPoint), tmpV.set(S.tipVel).nor());
                }
                break;
            }
            case "tornado": {
                // generous v4: open hand raised + held 1.2 s also summons it
                if (f.isOpen && f.raised && S.tornado == null) {
                    S.openRaiseTime += dt;
                    if (S.openRaiseTime > 1.2f * holdMul && S.tornadoCd <= 0) {
                        computeAim();
                        castTornado(new Vector3(aimPoint));
                        S.openRaiseTime = 0;
                        S.circlePts.clear();
                        break;
                    }
                } else if (!f.isOpen) S.openRaiseTime = 0;
                if (f.isOpen && S.tornado == null) {
                    S.circlePts.add(new float[]{hand.anchor.x, hand.anchor.z, now});
                    while (S.circlePts.size > 0 && now - S.circlePts.get(0)[2] > 1100) S.circlePts.removeIndex(0);
                    if (S.circlePts.size > 14) {
                        float cx = 0, cz = 0;
                        for (float[] p : S.circlePts) { cx += p[0]; cz += p[1]; }
                        cx /= S.circlePts.size; cz /= S.circlePts.size;
                        double sweep = 0; float spread = 0;
                        for (int i = 1; i < S.circlePts.size; i++) {
                            double a0 = Math.atan2(S.circlePts.get(i - 1)[1] - cz, S.circlePts.get(i - 1)[0] - cx);
                            double a1 = Math.atan2(S.circlePts.get(i)[1] - cz, S.circlePts.get(i)[0] - cx);
                            double da = a1 - a0;
                            while (da > Math.PI) da -= Math.PI * 2;
                            while (da < -Math.PI) da += Math.PI * 2;
                            sweep += da;
                        }
                        for (float[] p : S.circlePts) spread = Math.max(spread, (float) Math.hypot(p[0] - cx, p[1] - cz));
                        if (Math.abs(sweep) > 4.6 && spread > 0.35f && S.tornadoCd <= 0) {
                            computeAim();
                            castTornado(new Vector3(aimPoint));
                            S.circlePts.clear();
                        }
                    }
                } else if (!f.isOpen) S.circlePts.clear();
                break;
            }
            case "gravity": {
                if (f.isFist) {
                    S.gravFistTime += dt;
                    if (S.gravFistTime > 0.16f) S.gravArmed = true;
                } else {
                    if (S.gravArmed && f.isOpen && S.gravCd <= 0 && S.gravWell == null) {
                        computeAim();
                        castGravity(new Vector3(aimPoint));
                    }
                    S.gravArmed = false; S.gravFistTime = 0;
                }
                break;
            }
        }
        S.wasPinch = f.isPinch;
        computeAim();
    }

    private void winVel(Array<HistE> hist, Vector3 out, long nowP) {
        if (hist.size < 2) { out.set(0, 0, 0); return; }
        int i = 0;
        long target = nowP - 130;
        while (i < hist.size - 2 && hist.get(i + 1).t < target) i++;
        HistE a = hist.get(i), b = hist.get(hist.size - 1);
        float span = clamp((b.t - a.t) / 1000f, 0.05f, 0.5f);
        out.set((b.x - a.x) / span, (b.y - a.y) / span, (b.z - a.z) / span);
    }

    /* ============================== CHALLENGE ============================== */
    void spawnOrb() {
        float a = rnd(0, MathUtils.PI2), rr = rnd(4, 19);
        float x = MathUtils.cos(a) * rr, z = -5 + MathUtils.sin(a) * rr * 0.8f, y = rnd(1.6f, 5.4f);
        Physics.Body b = new Physics.Body();
        b.pos.set(x, y, z);
        b.half.set(0.45f, 0.45f, 0.45f);
        b.hp = 12; b.kind = Physics.Kind.ORB; b.floating = true; b.baseY = y;
        b.phase = rnd(0, 6.28f);
        b.mat = World3D.MAT_ORB;
        b.color = 0xffd76a;
        physics.add(b);
        world.attachBody(b);
        CH.orbs.add(b);
    }

    void onOrbDestroyed(Physics.Body b) {
        CH.orbs.removeValue(b, true);
        if (!CH.active) return;
        CH.score += 100;
        audio.play("score", 0.95f);
        // respawn after a delay, via a pending timer list encoded in stateT check
        pendingOrbRespawn = Math.min(pendingOrbRespawn + 1, 4);
        orbRespawnT = 1.2f;
    }
    private int pendingOrbRespawn = 0;
    private float orbRespawnT = 0;

    void startChallenge() {
        if (CH.active) return;
        CH.active = true; CH.score = 0; CH.time = 90;
        for (int i = 0; i < 12; i++) spawnOrb();
        audio.setTrack("challenge");
        toast("وضع التحدي: دمّر الأهداف!");
    }

    void endChallenge() {
        if (!CH.active) return;
        CH.active = false;
        for (int i = CH.orbs.size - 1; i >= 0; i--) {
            Physics.Body b = CH.orbs.get(i);
            world.detachBody(b);
            physics.remove(b);
        }
        CH.orbs.clear();
        pendingOrbRespawn = 0;
        audio.setTrack("game");
        audio.play("win", 0.95f);
        screen = SCR_CHEND;
    }

    private void stepChallenge(float dt) {
        if (pendingOrbRespawn > 0) {
            orbRespawnT -= dt;
            if (orbRespawnT <= 0) {
                if (CH.active && CH.orbs.size < 12) spawnOrb();
                pendingOrbRespawn--;
                orbRespawnT = 0.4f;
            }
        }
        if (!CH.active) return;
        CH.time -= dt;
        if (CH.time <= 0) { CH.time = 0; endChallenge(); }
    }

    /* ============================== 3D RENDER ============================== */
    private void renderWorld(float dt) {
        // v4.5: the shadow-map pass runs FIRST, before the game FBO is
        // bound, with its own depth-only batch. Two v4.4 defects are
        // removed by this structure: (1) the pass previously rendered
        // with the LIT DefaultShader, so the shadow map held lit colors
        // instead of the RGBA-packed depth DefaultShader's getShadow()
        // unpacks — garbage shadowing that blackened the textured
        // world on Baqer's phone; (2) the pass ran INSIDE the game
        // FBO window (nested FBO + the v4.3 re-bind), the only
        // structural difference from the proven tier-0 path, and on
        // device the composed frame came out vertically flipped.
        // Now the FBO window below is exactly the tier-0 sequence:
        // begin → clear → main pass → fx/lines → end.
        if (shadowLight != null) {
            tmpV.set(playerPos.x, 0, playerPos.z);
            shadowLight.begin(tmpV, cam3d.direction);
            shadowBatch.begin(shadowLight.getCamera());
            world.renderDepth(shadowBatch);
            shadowBatch.end();
            shadowLight.end();
        }
        fbo.begin();
        float skyR = 0.55f, skyG = 0.72f, skyB = 0.9f;
        if (settings.graphics == 3) { skyR = 0.62f; skyG = 0.74f; skyB = 0.86f; }
        Gdx.gl.glClearColor(skyR, skyG, skyB, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT | GL20.GL_DEPTH_BUFFER_BIT);

        modelBatch.begin(cam3d);
        world.render(modelBatch, env);
        if (hand.present) renderHandInstances(modelBatch);
        if (S.sun != null) modelBatch.render(S.sun, env);
        if (S.tornado != null) {
            modelBatch.render(S.tornado.cone1, env);
            modelBatch.render(S.tornado.cone2, env);
        }
        if (S.gravWell != null) modelBatch.render(S.gravWell.core, env);
        for (Proj p : projectiles) modelBatch.render(p.inst, env);
        modelBatch.end();

        fx.render(cam3d.position, cam3d.direction, cam3d.up, cam3d.combined);

        // world-space lines: lightning, shockwaves, circles, aim ring, gravity rings
        shapes3d.setProjectionMatrix(cam3d.combined);
        fx.renderLines(shapes3d);
        shapes3d.begin(ShapeRenderer.ShapeType.Line);
        if (screen == SCR_PLAY && hand.present) {
            Color.argb8888ToColor(tmpC, 0xff000000 | spell().color);
            shapes3d.setColor(tmpC.r, tmpC.g, tmpC.b, 0.85f);
            Fx.ring(shapes3d, aimPoint.x, Math.max(0.06f, aimPoint.y + 0.04f), aimPoint.z, 0.38f, 28);
        }
        if (S.charging) {
            float[] radii = {1.5f, 1.05f, 0.65f};
            int[] cols = {0xff8c3a, 0xffd23a, 0xff6a26};
            for (int i = 0; i < 3; i++) {
                float sc = 0.4f + S.charge * 0.9f;
                float alpha = (0.25f + S.charge * 0.75f) * (0.5f + i * 0.2f);
                tmpV.set(S.chargePoint.x, S.chargePoint.y + i * 0.03f, S.chargePoint.z);
                fx.magicCircle(shapes3d, tmpV, radii[i] * sc, S.chargeRot * (1.2f + i * 0.7f) * (i % 2 == 0 ? 1 : -1), cols[i], alpha);
            }
        }
        if (S.tornado != null) {
            Color.argb8888ToColor(tmpC, 0xff9fe870);
            shapes3d.setColor(tmpC.r, tmpC.g, tmpC.b, 0.6f);
            Fx.ring(shapes3d, S.tornado.point.x, 0.09f, S.tornado.point.z, 2.4f, 40);
        }
        if (S.gravWell != null) {
            drawGravRings(shapes3d);
        }
        shapes3d.end();
        // slash plane (glowing outline quad, fading)
        if (slashFx != null) {
            slashFx.t += dt;
            float f = slashFx.t / 0.24f;
            if (f >= 1) slashFx = null;
            else {
                Vector3 c = slashFx.c, sx = slashFx.sx, sy = slashFx.sy;
                float L = 2.6f * (1 + f * 0.25f), H = 0.42f;
                float[] xs = new float[4], ys = new float[4], zs = new float[4];
                int[] sgnL = {-1, 1, 1, -1}, sgnH = {-1, -1, 1, 1};
                for (int k = 0; k < 4; k++) {
                    xs[k] = c.x + sx.x * L * sgnL[k] + sy.x * H * sgnH[k];
                    ys[k] = c.y + sx.y * L * sgnL[k] + sy.y * H * sgnH[k];
                    zs[k] = c.z + sx.z * L * sgnL[k] + sy.z * H * sgnH[k];
                }
                shapes3d.begin(ShapeRenderer.ShapeType.Line);
                shapes3d.setColor(0.35f, 1f, 0.94f, 0.95f * (1 - f));
                for (int k = 0; k < 4; k++) {
                    int n = (k + 1) % 4;
                    shapes3d.line(xs[k], ys[k], zs[k], xs[n], ys[n], zs[n]);
                }
                shapes3d.line(xs[0], ys[0], zs[0], xs[2], ys[2], zs[2]);
                shapes3d.end();
            }
        }
        fbo.end();
    }

    private void drawGravRings(ShapeRenderer shapes) {
        GravWell G = S.gravWell;
        Color.argb8888ToColor(tmpC, 0xffc05aff);
        shapes.setColor(tmpC.r, tmpC.g, tmpC.b, 0.85f);
        ringTilted(shapes, G.point, 1.15f, 1.25f, stateT * 3.4f);
        Color.argb8888ToColor(tmpC, 0xff8a5aff);
        shapes.setColor(tmpC.r, tmpC.g, tmpC.b, 0.55f);
        ringTilted(shapes, G.point, 1.55f, 1.85f, -stateT * 2.4f);
    }

    private void ringTilted(ShapeRenderer shapes, Vector3 center, float r, float tilt, float phase) {
        // ring in the plane spanned by u=(1,0,0), v=(0,cos tilt,sin tilt), spun by phase around Y
        float ct = MathUtils.cos(tilt), st = MathUtils.sin(tilt);
        int segs = 40;
        float prevX = 0, prevY = 0, prevZ = 0;
        for (int i = 0; i <= segs; i++) {
            float a = phase + i / (float) segs * MathUtils.PI2;
            float lx = MathUtils.cos(a) * r, ly = MathUtils.sin(a) * r * ct, lz = MathUtils.sin(a) * r * st;
            // spin around Y
            float wx = center.x + lx, wy = center.y + ly, wz = center.z + lz;
            if (i > 0) shapes.line(prevX, prevY, prevZ, wx, wy, wz);
            prevX = wx; prevY = wy; prevZ = wz;
        }
    }

    private final Vector3 boneMid = new Vector3(), boneDir = new Vector3(), boneUp = new Vector3(0, 1, 0);
    private void renderHandInstances(ModelBatch batch) {
        for (int i = 0; i < 21; i++) {
            float sc = 0.058f * HandMath.JOINT_R[i] * (i == 4 || i == 8 || i == 12 || i == 16 || i == 20 ? 1.14f : 1f);
            jointInst[i].transform.setToTranslation(hand.world[i]);
            jointInst[i].transform.scale(sc, sc, sc);
            batch.render(jointInst[i], env);
        }
        for (int i = 0; i < HandMath.BONES.length; i++) {
            Vector3 a = hand.world[HandMath.BONES[i][0]], b = hand.world[HandMath.BONES[i][1]];
            boneMid.set(a).add(b).scl(0.5f);
            boneDir.set(b).sub(a);
            float len = Math.max(0.01f, boneDir.len());
            tmpQ.setFromCross(boneUp, boneDir.nor());
            float r = 0.043f * HandMath.BONE_R[i];
            boneInst[i].transform.set(boneMid, tmpQ, tmpV.set(r, len, r));
            batch.render(boneInst[i], env);
        }
        // palm: flattened ellipsoid oriented by the (5,9,17,0) frame — port of renderPalm
        Vector3 w0 = hand.world[0], w5 = hand.world[5], w9 = hand.world[9], w17 = hand.world[17];
        Vector3 px = tmpV.set(w17).sub(w5);
        float width = Math.max(0.05f, px.len()); px.nor();
        Vector3 pz = new Vector3(w9).sub(w0);
        float plen = Math.max(0.05f, pz.len()); pz.nor();
        Vector3 py = new Vector3(pz).crs(px).nor();
        pz.set(px).crs(py).nor();
        tmpM.set(px, py, pz, tmpV2.set(w0).add(w9).scl(0.5f).add(tmpV3.set(py).scl(0.012f)));
        tmpM.scale(width * 0.58f, 0.03f, plen * 0.6f);
        palmInst.transform.set(tmpM);
        batch.render(palmInst, env);
    }

    /* ============================== 2D OVERLAY / UI ============================== */
    private void renderOverlay2d(float dt) {
        int sw = Gdx.graphics.getWidth(), sh = Gdx.graphics.getHeight();
        batch2d.getProjectionMatrix().setToOrtho2D(0, 0, sw, sh);
        batch2d.begin();
        batch2d.draw(fbo.getColorBufferTexture(), 0, 0, sw, sh, 0, 1, 1, 0);
        batch2d.end();

        switch (screen) {
            case SCR_MENU: drawMenu(); break;
            case SCR_PLAY: drawHud(); break;
            case SCR_SETTINGS: drawSettings(); break;
            case SCR_PAUSE: drawPause(); break;
            case SCR_CHEND: drawChEnd(); break;
        }
    }

    private void drawMenu() {
        float uiW = ui.width(), uiH = ui.height();
        // Header (v4.4): measured, top-anchored stack — the title's top
        // edge sits a fixed margin below the screen top and every line is
        // shrunk to fit the screen width, so neither the title nor the
        // subtitle can clip/spill whatever the device font metrics are
        // (on Baqer's phone the fixed layout clipped the title at the top
        // and the subtitle overflowed both edges).
        ui.beginBatch();
        float titleBottom = ui.labelFitTop("السحر الصغير", uiW / 2, uiH - 16, 88, 0xffffd76a, uiW - 40);
        float subBottom = ui.labelFitTop("حرّك يدك أمام الكاميرا وألقِ التعاويذ — تماماً مثل الفيديو", uiW / 2, titleBottom - 8, 30, 0xffdfe8ff, uiW - 40);
        float stageBottom = worldMinimal
            ? ui.labelFitTop("وضع العالم الخفيف (تعذّر بناء العالم الكامل)", uiW / 2, subBottom - 8, 20, 0xffff9d9d, uiW - 40)
            : ui.labelFitTop("المرحلة: " + bootStage, uiW / 2, subBottom - 8, 20, 0xff8fa8cc, uiW - 40);
        ui.endBatch();
        // spell gallery (tap an icon to preview its gesture) — flows
        // under the header stack, compressing slightly when the stack
        // is tall, and never rising into it.
        float gy = Math.min(uiH - 250, stageBottom - 54);
        boolean compact = gy < uiH - 262;
        float rowStep = compact ? 96 : 104;
        for (int row = 0; row < 2; row++) {
            for (int c = 0; c < 5; c++) {
                int i = row * 5 + c;
                float cx = uiW / 2 + (c - 2) * 118, cy = gy - row * rowStep;
                if (ui.tapped(cx - 44, cy - 44, 88, 88)) {
                    setSpell(i, false);
                    audio.play("ui_click", 0.9f);
                }
                ui.spellIcon(SpellBook.SPELLS[i].id, cx, cy, 40, i == spellIdx);
            }
        }
        ui.beginBatch();
        ui.label(SpellBook.AR_NAMES[spellIdx] + " — " + SpellBook.SPELLS[spellIdx].hintAr, uiW / 2, Math.max(gy - (compact ? 216 : 232), 228), 28, 0xffbfe3ff);
        ui.endBatch();
        // bottom panel with main buttons
        float pw = 880, px = uiW / 2 - pw / 2, py = 36;
        ui.beginShapes();
        ui.panel(px, py, pw, 168);
        ui.endShapes();
        if (ui.tapped(px + 40, py + 88, 380, 64)) { audio.play("ui_click", 0.9f); enterGame(false); }
        if (ui.tapped(px + 460, py + 88, 380, 64)) { audio.play("ui_click", 0.9f); enterGame(true); }
        if (ui.tapped(px + 40, py + 16, 800, 56)) { audio.play("ui_click", 0.9f); settingsReturn = SCR_MENU; screen = SCR_SETTINGS; }
        ui.beginShapes();
        ui.buttonDraw(px + 40, py + 88, 380, 64, 0xf5a623, false);
        ui.buttonDraw(px + 460, py + 88, 380, 64, 0x3fae5a, false);
        ui.buttonDraw(px + 40, py + 16, 800, 56, 0x5a4fcf, false);
        ui.endShapes();
        ui.beginBatch();
        ui.label("ابدأ اللعب", px + 230, py + 120, 34, 0xff1c1430);
        ui.label("وضع التحدي", px + 650, py + 120, 34, 0xff10260f);
        ui.label("الإعدادات", px + 440, py + 44, 30, 0xffffffff);
        String st = frames.statusText();
        if (st != null && !st.isEmpty()) ui.label(st, uiW / 2, 14, 20, 0xff9fb4d8);
        ui.endBatch();
    }

    private void enterGame(boolean challenge) {
        // v4.1 Stage B: camera + landmarker start ONLY now (never at app
        // boot). The platform starts them async; any failure flips
        // trackingFailed() and the game continues in touch mode.
        try { frames.requestTrackingStart(); } catch (Throwable ignored) {}
        try { frames.diag("core: enter game (challenge=" + challenge + ")"); } catch (Throwable ignored) {}
        screen = SCR_PLAY;
        if (challenge) {
            audio.setTrack("challenge");
            startChallenge();
        } else {
            audio.setTrack("game");
        }
        hintSpell = spellIdx; hintT = 3f;
    }

    private void drawHud() {
        float uiW = ui.width(), uiH = ui.height();
        // pause button (top-right)
        if (ui.tapped(uiW - 92, uiH - 84, 68, 68)) { screen = SCR_PAUSE; audio.play("ui_click", 0.9f); }
        ui.beginShapes();
        ui.roundedRect(uiW - 92, uiH - 84, 68, 68, 14, 0x141b38, 0.85f);
        ui.setColorHex(0xffffff, 1);
        ui.shapes.rect(uiW - 68, uiH - 62, 9, 26);
        ui.shapes.rect(uiW - 51, uiH - 62, 9, 26);
        ui.endShapes();
        // joystick
        ui.beginShapes();
        ui.drawJoystick();
        ui.endShapes();
        // spell bar (bottom center)
        float barY = 58;
        for (int i = 0; i < 10; i++) {
            float cx = uiW / 2 + (i - 4.5f) * 66;
            if (ui.tapped(cx - 30, barY - 30, 60, 60)) { setSpell(i, false); }
            ui.spellIcon(SpellBook.SPELLS[i].id, cx, barY, 27, i == spellIdx);
        }
        // v4.1: with no hand tracked, a clean tap on the world casts the
        // selected spell at the tap point (touch mode). Runs after all
        // button hit-tests so their taps are already consumed.
        if (!hand.present) checkTapCast();
        // PiP + tracking lines + fps
        float pipW = settings.pipSize == 0 ? 200 : settings.pipSize == 2 ? 340 : 264;
        float pipH = pipW * 0.75f;
        float pipX = 16, pipY = uiH - pipH - 16;
        if (settings.pipOn) drawPip(pipX, pipY, pipW, pipH);
        ui.beginBatch();
        float ly = settings.pipOn ? pipY - 24 : uiH - 30;
        if (settings.fpsCounter) {
            ui.label("FPS: " + Math.round(fpsSmooth), 16, ly, 24, 0xffffffff, false);
            ly -= 30;
        }
        if (CH.active) {
            ui.label("النقاط: " + CH.score, uiW / 2, uiH - 36, 34, 0xffffd76a);
            ui.label("الوقت: " + Math.max(0, (int) Math.ceil(CH.time)), uiW / 2, uiH - 76, 30, 0xffffffff);
        }
        if (S.charging) {
            // charge label; bar drawn in shapes below
            ui.label("الشحن " + Math.round(S.charge * 100) + "%", uiW / 2, 150, 26, 0xffffb37a);
        }
        if (hintT > 0 && hintSpell >= 0) {
            ui.label(SpellBook.AR_NAMES[hintSpell], uiW / 2, uiH - 120, 34, 0xffffd76a);
            ui.label(SpellBook.SPELLS[hintSpell].hintAr, uiW / 2, uiH - 156, 26, 0xffdfe8ff);
        }
        if (toastT > 0 && toastText != null) {
            ui.label(toastText, uiW / 2, uiH - 200, 30, 0xffffffff);
        }
        if (!hand.present && screen == SCR_PLAY) {
            if (frames.trackingFailed()) {
                ui.label("تعذّر تشغيل تتبع اليد — وضع اللمس", uiW / 2, 190, 28, 0xffff9d9d);
                ui.label("المس الشاشة لإلقاء التعويذة المختارة", uiW / 2, 158, 24, 0xffdfe8ff);
            } else {
                ui.label("أرِ الكاميرا يدك", uiW / 2, 190, 28, 0xffff9d9d);
            }
        }
        ui.endBatch();
        if (S.charging) {
            ui.beginShapes();
            ui.roundedRect(uiW / 2 - 160, 158, 320, 16, 8, 0x141b38, 0.85f);
            ui.roundedRect(uiW / 2 - 157, 161, 314 * S.charge, 10, 5, 0xff8c3a, 1);
            ui.endShapes();
        }
    }

    private void drawPip(float x, float y, float w, float h) {
        byte[] rgba = frames.rgba();
        int fw = frames.width(), fh = frames.height();
        if (rgba == null || fw <= 0 || fh <= 0) {
            ui.beginShapes();
            ui.roundedRect(x, y, w, h, 10, 0x0a0e22, 0.9f);
            ui.endShapes();
            return;
        }
        if (pipTexture == null || pipPixmap == null || pipPixmap.getWidth() != fw || pipPixmap.getHeight() != fh) {
            if (pipTexture != null) pipTexture.dispose();
            if (pipPixmap != null) pipPixmap.dispose();
            pipPixmap = new Pixmap(fw, fh, Pixmap.Format.RGBA8888);
            pipTexture = new Texture(pipPixmap);
            pipSeq = -1;
        }
        if (frames.seq() != pipSeq) {
            pipSeq = frames.seq();
            pipPixmap.getPixels().clear();
            pipPixmap.getPixels().put(rgba);
            pipPixmap.getPixels().rewind();
            pipTexture.draw(pipPixmap, 0, 0);
        }
        batch2d.setProjectionMatrix(ui.cam.combined);
        batch2d.begin();
        batch2d.draw(pipTexture, x, y, w, h);
        batch2d.end();
        // tracking lines from the RAW latest sample — same image space as the frame
        LandmarkStream.Sample raw = stream.rawLatest;
        if (settings.trackingLines && raw != null && hand.present) {
            ShapeRenderer sh = ui.shapes;
            sh.setProjectionMatrix(ui.cam.combined);
            sh.begin(ShapeRenderer.ShapeType.Line);
            sh.setColor(0.25f, 1f, 0.75f, 0.95f);
            for (int[] b : HandMath.BONES) {
                float x1 = x + raw.pts[b[0] * 3] * w, y1 = y + (1 - raw.pts[b[0] * 3 + 1]) * h;
                float x2 = x + raw.pts[b[1] * 3] * w, y2 = y + (1 - raw.pts[b[1] * 3 + 1]) * h;
                sh.line(x1, y1, x2, y2);
            }
            sh.end();
            sh.begin(ShapeRenderer.ShapeType.Filled);
            sh.setColor(0.92f, 1f, 0.96f, 1);
            for (int i = 0; i < 21; i++) {
                float px = x + raw.pts[i * 3] * w, py = y + (1 - raw.pts[i * 3 + 1]) * h;
                sh.circle(px, py, i == 0 ? 5 : 3.5f);
            }
            sh.end();
        }
        // border
        ui.beginShapes();
        ui.setColorHex(0xffc93a, 0.8f);
        ui.shapes.rectLine(x, y, x + w, y, 2);
        ui.shapes.rectLine(x, y + h, x + w, y + h, 2);
        ui.shapes.rectLine(x, y, x, y + h, 2);
        ui.shapes.rectLine(x + w, y, x + w, y + h, 2);
        ui.endShapes();
    }

    /* ---------------- settings / pause / challenge-end ---------------- */
    private boolean toggleRow(float x, float y, float w, String label, boolean value) {
        ui.beginBatch();
        ui.label(label, x + w, y, 28, 0xffffffff, false);
        // note: label drawn right-aligned by passing right edge with centered=false is left-aligned;
        // Arabic labels read fine left-aligned too; keep simple layout below.
        ui.endBatch();
        float bx = x, bw = 120;
        if (ui.tapped(bx, y - 20, bw, 40)) { audio.play("ui_click", 0.9f); return !value; }
        ui.beginShapes();
        ui.roundedRect(bx, y - 20, bw, 40, 12, value ? 0x3fae5a : 0x5a2333, 0.95f);
        ui.endShapes();
        ui.beginBatch();
        ui.label(value ? "مفعّل" : "مغلق", bx + bw / 2, y, 24, 0xffffffff);
        ui.endBatch();
        return value;
    }

    private int segmentRow(float x, float y, float w, String[] options, int current) {
        int n = options.length;
        float bw = w / n;
        int clicked = -1;
        for (int i = 0; i < n; i++) {
            if (ui.tapped(x + i * bw + 3, y - 20, bw - 6, 40)) clicked = i;
        }
        ui.beginShapes();
        for (int i = 0; i < n; i++) {
            ui.roundedRect(x + i * bw + 3, y - 20, bw - 6, 40, 10, i == current ? 0xf5a623 : 0x2c3568, 0.95f);
        }
        ui.endShapes();
        ui.beginBatch();
        for (int i = 0; i < n; i++) {
            ui.label(options[i], x + i * bw + bw / 2, y, 23, i == current ? 0xff1c1430 : 0xffffffff);
        }
        ui.endBatch();
        return clicked;
    }

    private void drawSettings() {
        float uiW = ui.width(), uiH = ui.height();
        float pw = 900, px = uiW / 2 - pw / 2, py = 24, ph = uiH - 48;
        ui.beginShapes();
        ui.panel(px, py, pw, ph);
        ui.endShapes();
        ui.beginBatch();
        ui.label("الإعدادات", uiW / 2, py + ph - 40, 40, 0xffffd76a);
        ui.endBatch();
        float rowY = py + ph - 104;
        float lx = px + 470, cx = px + 40, cw = 400;
        // music
        boolean mOn = toggleRow(cx, rowY, cw, "", settings.musicOn);
        if (mOn != settings.musicOn) { settings.musicOn = mOn; audio.applyVolumes(); settings.save(); }
        ui.beginBatch(); ui.labelRight("الموسيقى", px + pw - 30, rowY, 28, 0xffffffff); ui.endBatch();
        rowY -= 54;
        ui.beginShapes();
        float mv = ui.slider(cx + 130, rowY + 20, 260, settings.musicVol);
        ui.endShapes();
        if (mv != settings.musicVol) { settings.musicVol = mv; audio.applyVolumes(); settings.save(); }
        ui.beginBatch(); ui.labelRight("مستوى الموسيقى", px + pw - 30, rowY + 20, 24, 0xffb9c6e8); ui.endBatch();
        rowY -= 54;
        boolean sOn = toggleRow(cx, rowY + 20, cw, "", settings.sfxOn);
        if (sOn != settings.sfxOn) { settings.sfxOn = sOn; audio.applyVolumes(); settings.save(); }
        ui.beginBatch(); ui.labelRight("المؤثرات الصوتية", px + pw - 30, rowY + 20, 28, 0xffffffff); ui.endBatch();
        rowY -= 54;
        ui.beginShapes();
        float sv = ui.slider(cx + 130, rowY + 20, 260, settings.sfxVol);
        ui.endShapes();
        if (sv != settings.sfxVol) { settings.sfxVol = sv; audio.applyVolumes(); settings.save(); }
        ui.beginBatch(); ui.labelRight("مستوى المؤثرات", px + pw - 30, rowY + 20, 24, 0xffb9c6e8); ui.endBatch();
        rowY -= 60;
        int gfx = segmentRow(cx, rowY + 20, cw, Settings.GFX_NAMES, settings.graphics);
        if (gfx >= 0 && gfx != settings.graphics) { settings.graphics = gfx; applyGraphics(); audio.play("ui_click", 0.9f); settings.save(); }
        ui.beginBatch(); ui.labelRight("الجرافيك", px + pw - 30, rowY + 20, 28, 0xffffffff); ui.endBatch();
        rowY -= 54;
        int fps = segmentRow(cx, rowY + 20, cw, new String[]{"تلقائي", "30", "60", "90", "120"}, fpsIndex());
        if (fps >= 0) { settings.fpsTarget = fps == 0 ? 0 : new int[]{30, 60, 90, 120}[fps - 1]; audio.play("ui_click", 0.9f); settings.save(); }
        ui.beginBatch(); ui.labelRight("حدّ الفريمات", px + pw - 30, rowY + 20, 28, 0xffffffff); ui.endBatch();
        rowY -= 54;
        int handSeg = segmentRow(cx, rowY + 20, cw, new String[]{"اليمين", "اليسار"}, settings.handRight ? 0 : 1);
        if (handSeg >= 0) { settings.handRight = handSeg == 0; stream.wantRight = settings.handRight; audio.play("ui_click", 0.9f); settings.save(); }
        ui.beginBatch(); ui.labelRight("الإيد المستخدمة", px + pw - 30, rowY + 20, 28, 0xffffffff); ui.endBatch();
        rowY -= 54;
        boolean fc = toggleRow(cx, rowY + 20, cw, "", settings.fpsCounter);
        if (fc != settings.fpsCounter) { settings.fpsCounter = fc; settings.save(); }
        boolean tl = toggleRow(cx + 200, rowY + 20, cw, "", settings.trackingLines);
        if (tl != settings.trackingLines) { settings.trackingLines = tl; settings.save(); }
        ui.beginBatch();
        float lblLeft = ui.labelRight("عداد الفريمات", px + pw - 30, rowY + 20, 26, 0xffffffff);
        ui.labelRight("خطوط التتبع", lblLeft - 24, rowY + 20, 26, 0xffffffff);
        ui.endBatch();
        rowY -= 54;
        ui.beginShapes();
        float sens = ui.slider(cx + 130, rowY + 20, 260, (settings.sensitivity - 0.5f) / 1.1f);
        ui.endShapes();
        float newSens = 0.5f + sens * 1.1f;
        if (Math.abs(newSens - settings.sensitivity) > 0.001f) { settings.sensitivity = newSens; settings.save(); }
        ui.beginBatch(); ui.labelRight("حساسية التتبع", px + pw - 30, rowY + 20, 24, 0xffb9c6e8); ui.endBatch();
        rowY -= 54;
        ui.beginShapes();
        float hold = ui.slider(cx + 130, rowY + 20, 260, (settings.holdTime - 0.6f) / 1.0f);
        ui.endShapes();
        float newHold = 0.6f + hold * 1.0f;
        if (Math.abs(newHold - settings.holdTime) > 0.001f) { settings.holdTime = newHold; settings.save(); }
        ui.beginBatch(); ui.labelRight("زمن الإيماءة", px + pw - 30, rowY + 20, 24, 0xffb9c6e8); ui.endBatch();
        rowY -= 54;
        boolean pip = toggleRow(cx, rowY + 20, cw, "", settings.pipOn);
        if (pip != settings.pipOn) { settings.pipOn = pip; settings.save(); }
        int psz = segmentRow(cx + 200, rowY + 20, 200, new String[]{"ص", "و", "ك"}, settings.pipSize);
        if (psz >= 0) { settings.pipSize = psz; audio.play("ui_click", 0.9f); settings.save(); }
        ui.beginBatch(); ui.labelRight("معاينة الكامرة", px + pw - 30, rowY + 20, 26, 0xffffffff); ui.endBatch();
        // back
        float bw = 300, bx = uiW / 2 - bw / 2, by = py + 18;
        if (ui.tapped(bx, by, bw, 52)) { audio.play("ui_click", 0.9f); screen = settingsReturn; }
        ui.beginShapes();
        ui.buttonDraw(bx, by, bw, 52, 0xf5a623, false);
        ui.endShapes();
        ui.beginBatch();
        ui.label("رجوع", uiW / 2, by + 26, 28, 0xff1c1430);
        ui.endBatch();
    }

    private int fpsIndex() {
        switch (settings.fpsTarget) { case 30: return 1; case 60: return 2; case 90: return 3; case 120: return 4; default: return 0; }
    }

    private void drawPause() {
        float uiW = ui.width(), uiH = ui.height();
        float pw = 480, px = uiW / 2 - pw / 2, py = uiH / 2 - 190, ph = 380;
        ui.beginShapes();
        ui.panel(px, py, pw, ph);
        ui.endShapes();
        ui.beginBatch();
        ui.label("إيقاف مؤقت", uiW / 2, py + ph - 46, 38, 0xffffd76a);
        ui.endBatch();
        String[] labels = {"استئناف", "الإعدادات", CH.active ? "إنهاء التحدي" : "القائمة الرئيسية"};
        for (int i = 0; i < 3; i++) {
            float by = py + ph - 130 - i * 78;
            if (ui.tapped(px + 50, by, pw - 100, 60)) {
                audio.play("ui_click", 0.9f);
                if (i == 0) screen = SCR_PLAY;
                else if (i == 1) { settingsReturn = SCR_PAUSE; screen = SCR_SETTINGS; }
                else {
                    if (CH.active) { endChallenge(); screen = SCR_MENU; audio.setTrack("menu"); }
                    else { screen = SCR_MENU; audio.setTrack("menu"); }
                }
            }
            ui.beginShapes();
            ui.buttonDraw(px + 50, by, pw - 100, 60, i == 0 ? 0xf5a623 : 0x5a4fcf, false);
            ui.endShapes();
            ui.beginBatch();
            ui.label(labels[i], uiW / 2, by + 30, 28, i == 0 ? 0xff1c1430 : 0xffffffff);
            ui.endBatch();
        }
    }

    private void drawChEnd() {
        float uiW = ui.width(), uiH = ui.height();
        float pw = 520, px = uiW / 2 - pw / 2, py = uiH / 2 - 170, ph = 340;
        ui.beginShapes();
        ui.panel(px, py, pw, ph);
        ui.endShapes();
        ui.beginBatch();
        ui.label("انتهى التحدي!", uiW / 2, py + ph - 52, 40, 0xffffd76a);
        ui.label("نتيجتك: " + CH.score, uiW / 2, py + ph - 116, 36, 0xffffffff);
        ui.endBatch();
        String[] labels = {"العب مجدداً", "القائمة الرئيسية"};
        for (int i = 0; i < 2; i++) {
            float by = py + ph - 200 - i * 76;
            if (ui.tapped(px + 60, by, pw - 120, 58)) {
                audio.play("ui_click", 0.9f);
                if (i == 0) { screen = SCR_PLAY; startChallenge(); }
                else { screen = SCR_MENU; audio.setTrack("menu"); }
            }
            ui.beginShapes();
            ui.buttonDraw(px + 60, by, pw - 120, 58, i == 0 ? 0x3fae5a : 0x5a4fcf, false);
            ui.endShapes();
            ui.beginBatch();
            ui.label(labels[i], uiW / 2, by + 29, 28, 0xffffffff);
            ui.endBatch();
        }
    }

    /* ============================== SMOKE TEST ============================== */
    private static final float[][] SMOKE_OPEN = {
        {0.50f,0.64f,0},{0.42f,0.58f,0},{0.36f,0.52f,0},{0.31f,0.47f,0},{0.27f,0.42f,0},
        {0.44f,0.44f,0},{0.43f,0.34f,0},{0.42f,0.27f,0},{0.42f,0.20f,0},
        {0.52f,0.43f,0},{0.52f,0.32f,0},{0.52f,0.24f,0},{0.52f,0.17f,0},
        {0.59f,0.44f,0},{0.60f,0.34f,0},{0.60f,0.27f,0},{0.61f,0.21f,0},
        {0.66f,0.46f,0},{0.67f,0.39f,0},{0.68f,0.33f,0},{0.69f,0.28f,0}
    };

    private void pushSmokeHand() {
        float[][][] hands = new float[1][21][3];
        for (int i = 0; i < 21; i++) { hands[0][i][0] = SMOKE_OPEN[i][0]; hands[0][i][1] = SMOKE_OPEN[i][1]; hands[0][i][2] = 0; }
        stream.push(nowMs(), hands, new String[]{"Right"});
    }

    private void runSmoke(float dt) {
        smokeT += dt;
        try {
            if (smokeStage == 0 && smokeT > 0.2f) {
                smokeStage = 1;
                enterGame(false);
                smokeLog += "entered game\n";
            } else if (smokeStage == 1) {
                if (smokeTrackFail && !smokeTouchChecked) {
                    // v4.1 case: tracker init "failed" — the game must be
                    // in play, in touch mode, and tap-casts must work.
                    smokeTouchChecked = true;
                    if (!frames.trackingFailed()) { smokeFailed = true; smokeLog += "FAIL: trackfail stub not reporting failure\n"; smokeDone = true; return; }
                    setSpell(1, true); touchCastAt(new Vector3(0, 1.5f, -6));   // explosion at tap point
                    setSpell(7, true); touchCastAt(new Vector3(0, 1.5f, -6));   // slash
                    setSpell(8, true); touchCastAt(new Vector3(0, 0, -6));      // tornado
                    setSpell(5, true); touchCastAt(new Vector3(0, 1.5f, -6));   // ice barrage (touch scheduler branch)
                    setSpell(0, true);
                    if (screen != SCR_PLAY) { smokeFailed = true; smokeLog += "FAIL: left play screen in touch mode\n"; smokeDone = true; return; }
                    smokeLog += "touchmode ok: trackingFailed -> in play, tap-casts fired, no exception\n";
                }
                pushSmokeHand();
                if (smokeT > 1.4f) {
                    smokeStage = 2;
                    if (!hand.present) { smokeFailed = true; smokeLog += "FAIL: hand not present after synthetic open hand\n"; smokeDone = true; return; }
                    smokeLog += "hand present ok; features open=" + features.isOpen + "\n";
                }
            } else if (smokeStage == 2 && smokeT > 1.8f) {
                smokeStage = 3;
                setSpell(1, true); startCharge(); S.charge = 0.8f; detonate();
                setSpell(3, true); spawnSun(); throwSun();
                setSpell(4, true); castZeus();
                setSpell(7, true); castSlash(new Vector3(aimPoint), new Vector3(1, 0.2f, 0));
                setSpell(8, true); castTornado(new Vector3(0, 0, -6));
                setSpell(9, true); castGravity(new Vector3(0, 1, -6));
                setSpell(5, true); S.iceBarrage = 3;
                setSpell(6, true); fireMeteor(new Vector3(0, 0, -10));
                setSpell(2, true); fireBolt(new Vector3(hand.world[8]), new Vector3(0, 0, -1));
                setSpell(0, true); tryGrab(); releaseGrab(true);
                smokeLog += "all spell cast paths exercised; bodies=" + physics.bodies.size + "\n";
            } else if (smokeStage == 3 && smokeT > 2.6f) {
                smokeStage = 4;
                startChallenge();
                if (!CH.active) { smokeFailed = true; smokeLog += "FAIL: challenge did not start\n"; smokeDone = true; return; }
                endChallenge();
                screen = SCR_PLAY;
                smokeLog += "challenge start/end ok\n";
            } else if (smokeStage == 4 && smokeT > 3.6f) {
                smokeStage = 5;
                if (physics.bodies.size < 50) { smokeFailed = true; smokeLog += "FAIL: too few bodies " + physics.bodies.size + "\n"; }
                else smokeLog += "SMOKE_OK bodies=" + physics.bodies.size + " active=" + physics.activeCount() + " particles=" + fx.aliveCount() + "\n";
                smokeDone = true;
            }
        } catch (Throwable t) {
            smokeFailed = true;
            smokeLog += "FAIL: exception in smoke stage " + smokeStage + ": " + t + "\n";
            java.io.StringWriter sw = new java.io.StringWriter();
            t.printStackTrace(new java.io.PrintWriter(sw));
            smokeLog += sw.toString();
            smokeDone = true;
        }
    }

    @Override
    public void dispose() {
        if (batch2d != null) batch2d.dispose();
        if (modelBatch != null) modelBatch.dispose();
        if (shadowBatch != null) shadowBatch.dispose();
        if (fbo != null) fbo.dispose();
        if (world != null) world.dispose();
        if (fx != null) fx.dispose();
        if (ui != null) ui.dispose();
        if (shapes3d != null) shapes3d.dispose();
        if (audio != null) audio.dispose();
        if (shadowLight != null) shadowLight.dispose();
        for (Model m : ownModels) m.dispose();
        if (pipTexture != null) pipTexture.dispose();
        if (pipPixmap != null) pipPixmap.dispose();
        texts.disposeAll();
    }
}
