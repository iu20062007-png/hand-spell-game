package com.iu20062007.handspell.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Environment;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.ModelBatch;
import com.badlogic.gdx.graphics.g3d.ModelInstance;
import com.badlogic.gdx.graphics.g3d.attributes.BlendingAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.ColorAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.DepthTestAttribute;
import com.badlogic.gdx.graphics.g3d.attributes.TextureAttribute;
import com.badlogic.gdx.graphics.g3d.loader.G3dModelLoader;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.JsonReader;

/**
 * The world: tiled-grass terrain, Kenney (CC0) model dressing, two block
 * towers (dynamic AABB bodies), part-built DESTRUCTIBLE houses, fellable
 * trees and a windmill. Physics bodies link to model instances through
 * BodyNode; transforms sync from the physics state every frame.
 */
public class World3D {
    public static final int MAT_STONE = 0, MAT_STONE2 = 1, MAT_WOOD = 2, MAT_ROOF = 3,
        MAT_WALL = 4, MAT_DEBRIS = 5, MAT_ORB = 6, MAT_ICE = 7;

    public static class BodyNode {
        public Physics.Body body;
        public ModelInstance inst;
    }

    public static class TreeRec {
        public ModelInstance inst;
        public Vector3 base = new Vector3();
        public float hp = 30, scale = 7, yaw = 0;
        public int state = 0; // 0 standing, 1 falling, 2 down
        public float fallT = 0;
        public Vector3 fallAxis = new Vector3(1, 0, 0);
    }

    private final Array<ModelInstance> statics = new Array<>();
    private final Array<BodyNode> bodyNodes = new Array<>();
    public final Array<TreeRec> trees = new Array<>();
    private final Array<Model> loadedModels = new Array<>();
    private final Model[] boxModels = new Model[8];
    private ModelInstance windmillBlades;
    private final Vector3 windmillHub = new Vector3();
    private float windmillAngle = 0;
    private final Array<ModelInstance> clouds = new Array<>();
    private Physics physics;
    private final RandomXS128 rng = new RandomXS128(20261209L);
    private final Matrix4 tmpM = new Matrix4();
    private final Quaternion tmpQ = new Quaternion();
    private final Vector3 tmpV = new Vector3();

    private Texture tex(String name) {
        Texture t = new Texture(Gdx.files.internal("tex/" + name));
        t.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        t.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
        return t;
    }

    private Material matTex(Texture t, float r, float g, float b) {
        Material m = new Material(TextureAttribute.createDiffuse(t));
        m.set(ColorAttribute.createDiffuse(r, g, b, 1));
        return m;
    }

    public void build(Physics physics) {
        this.physics = physics;
        ModelBuilder mb = new ModelBuilder();
        long attrs = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates;
        buildBoxModels(mb, attrs);
        buildTerrain(mb, attrs);
        buildDressing();
        buildTower(-2, -17, 9, MAT_STONE);
        buildTower(15, -32, 7, MAT_STONE2);
        buildHouse(-11, -4, 0.35f);
        buildHouse(9, 6, -0.5f);
        buildHouse(-20, -22, 0.9f);
        buildHouse(22, -12, 2.6f);
        buildWindmill(-17, 8);
        buildClouds(mb, attrs);
    }

    /**
     * v4.1 fallback: if the full world build throws on a device (a model
     * or texture the desktop smoke test couldn't foresee), the game still
     * opens with terrain + clouds + the shared box models (so spells,
     * debris and challenge orbs keep working) instead of dying at boot.
     */
    public void buildMinimal(Physics physics) {
        this.physics = physics;
        ModelBuilder mb = new ModelBuilder();
        long attrs = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates;
        buildBoxModels(mb, attrs);
        buildTerrain(mb, attrs);
        buildClouds(mb, attrs);
    }

    private void buildBoxModels(ModelBuilder mb, long attrs) {
        Material[] mats = new Material[8];
        mats[MAT_STONE] = matTex(tex("stone_diffuse.png"), 1, 1, 1);
        mats[MAT_STONE2] = matTex(tex("stone2_diffuse.png"), 1, 1, 1);
        mats[MAT_WOOD] = matTex(tex("wood_diffuse.png"), 1, 1, 1);
        mats[MAT_ROOF] = matTex(tex("roof_diffuse.png"), 1, 1, 1);
        mats[MAT_WALL] = matTex(tex("wall_diffuse.png"), 1, 1, 1);
        mats[MAT_DEBRIS] = new Material(ColorAttribute.createDiffuse(0.6f, 0.58f, 0.54f, 1));
        mats[MAT_ORB] = new Material(ColorAttribute.createDiffuse(1f, 0.84f, 0.42f, 1),
            ColorAttribute.createEmissive(0.9f, 0.55f, 0.1f, 1));
        mats[MAT_ICE] = new Material(ColorAttribute.createDiffuse(0.75f, 0.93f, 1f, 1),
            ColorAttribute.createEmissive(0.2f, 0.45f, 0.7f, 1));
        for (int i = 0; i < 8; i++) {
            if (i == MAT_ORB) { // challenge orbs are spheres, not boxes
                boxModels[i] = mb.createSphere(1, 1, 1, 14, 10, mats[i], attrs);
                loadedModels.add(boxModels[i]);
                continue;
            }
            mb.begin();
            MeshPartBuilder pb = mb.part("box", GL20.GL_TRIANGLES, attrs, mats[i]);
            pb.box(1, 1, 1);
            boxModels[i] = mb.end();
            loadedModels.add(boxModels[i]);
        }
    }

    private void buildTerrain(ModelBuilder mb, long attrs) {
        Texture grass = tex("grass_diffuse.png");
        mb.begin();
        MeshPartBuilder pb = mb.part("ground", GL20.GL_TRIANGLES, attrs, matTex(grass, 1, 1, 1));
        pb.box(0, -0.06f, 0, 460, 0.12f, 460);
        Model ground = mb.end();
        loadedModels.add(ground);
        // tile the grass UVs (box vertex layout: pos3+norm3+uv2)
        com.badlogic.gdx.graphics.Mesh mesh = ground.meshes.get(0);
        int stride = mesh.getVertexSize() / 4;
        float[] verts = new float[mesh.getNumVertices() * stride];
        mesh.getVertices(verts);
        for (int i = 0; i < mesh.getNumVertices(); i++) {
            verts[i * stride + 6] *= 110;
            verts[i * stride + 7] *= 110;
        }
        mesh.setVertices(verts);
        statics.add(new ModelInstance(ground));
        // dirt patch at spawn
        mb.begin();
        MeshPartBuilder pb2 = mb.part("dirt", GL20.GL_TRIANGLES, attrs, matTex(tex("dirt_diffuse.png"), 1, 1, 1));
        pb2.box(0, 0.005f, 6, 7, 0.02f, 9);
        Model dirt = mb.end();
        loadedModels.add(dirt);
        statics.add(new ModelInstance(dirt));
    }

    private Model loadModel(String name) {
        Model m = new G3dModelLoader(new JsonReader()).loadModel(Gdx.files.internal("models/" + name));
        loadedModels.add(m);
        return m;
    }

    private ModelInstance place(Model m, float x, float z, float scale, float yawDeg) {
        ModelInstance inst = new ModelInstance(m);
        inst.transform.setToTranslation(x, 0, z);
        inst.transform.rotate(0, 1, 0, yawDeg);
        inst.transform.scale(scale, scale, scale);
        statics.add(inst);
        return inst;
    }

    private boolean clearOf(float x, float z, float r) {
        // keep spawn + towers + houses surroundings readable
        float[][] keep = {{0, 10.5f, 7}, {-2, -17, 6}, {15, -32, 6}, {-11, -4, 5.5f}, {9, 6, 5.5f}, {-20, -22, 5.5f}, {22, -12, 5.5f}, {-17, 8, 4}};
        for (float[] k : keep) {
            float dx = x - k[0], dz = z - k[1];
            if (dx * dx + dz * dz < (k[2] + r) * (k[2] + r)) return false;
        }
        return true;
    }

    private void buildDressing() {
        String[] treeNames = {"tree_default.g3dj", "tree_oak.g3dj", "tree_detailed.g3dj", "tree_fat.g3dj",
            "tree_cone.g3dj", "tree_pineRoundA.g3dj", "tree_pineTallA_detailed.g3dj", "tree_small.g3dj", "tree_thin.g3dj"};
        Model[] treeModels = new Model[treeNames.length];
        for (int i = 0; i < treeNames.length; i++) treeModels[i] = loadModel(treeNames[i]);
        String[] rockNames = {"rock_largeA.g3dj", "rock_largeC.g3dj", "rock_smallA.g3dj", "rock_smallTopA.g3dj", "rock_tallB.g3dj", "stone_smallA.g3dj"};
        Model[] rockModels = new Model[rockNames.length];
        for (int i = 0; i < rockNames.length; i++) rockModels[i] = loadModel(rockNames[i]);
        Model bush = loadModel("plant_bush.g3dj"), bushL = loadModel("plant_bushLarge.g3dj");
        Model grassL = loadModel("grass_large.g3dj");
        Model[] flowers = {loadModel("flower_redA.g3dj"), loadModel("flower_purpleA.g3dj"), loadModel("flower_yellowA.g3dj")};
        Model mushroom = loadModel("mushroom_red.g3dj");
        Model stump = loadModel("stump_round.g3dj"), log = loadModel("log.g3dj");
        Model fence = loadModel("fence_simple.g3dj"), fenceP = loadModel("fence_planks.g3dj");
        Model campfire = loadModel("campfire_stones.g3dj"), tent = loadModel("tent_smallClosed.g3dj");

        // trees (all fellable)
        int placedTrees = 0, guard = 0;
        while (placedTrees < 46 && guard++ < 400) {
            float a = rng.nextFloat() * MathUtils.PI2;
            float rr = 14 + rng.nextFloat() * 85;
            float x = MathUtils.cos(a) * rr, z = MathUtils.sin(a) * rr - 8;
            if (!clearOf(x, z, 2)) continue;
            float sc = 5.5f + rng.nextFloat() * 3.5f;
            ModelInstance inst = place(treeModels[rng.nextInt(treeModels.length)], x, z, sc, rng.nextFloat() * 360);
            TreeRec t = new TreeRec();
            t.inst = inst; t.base.set(x, 0, z); t.scale = sc; t.yaw = 0; t.hp = 26 + rng.nextFloat() * 10;
            trees.add(t);
            placedTrees++;
        }
        // rocks / stumps / logs (static dressing)
        for (int i = 0; i < 26; i++) {
            float a = rng.nextFloat() * MathUtils.PI2, rr = 10 + rng.nextFloat() * 90;
            float x = MathUtils.cos(a) * rr, z = MathUtils.sin(a) * rr - 6;
            if (!clearOf(x, z, 1)) continue;
            place(rockModels[rng.nextInt(rockModels.length)], x, z, 1.6f + rng.nextFloat() * 2.6f, rng.nextFloat() * 360);
        }
        for (int i = 0; i < 8; i++) {
            float x = -30 + rng.nextFloat() * 60, z = -40 + rng.nextFloat() * 55;
            if (!clearOf(x, z, 1)) continue;
            place(rng.nextBoolean() ? stump : log, x, z, 1.6f + rng.nextFloat(), rng.nextFloat() * 360);
        }
        // bushes, grass tufts, flowers, mushrooms
        for (int i = 0; i < 30; i++) {
            float x = -55 + rng.nextFloat() * 110, z = -60 + rng.nextFloat() * 85;
            if (!clearOf(x, z, 0.5f)) continue;
            place(rng.nextBoolean() ? bush : bushL, x, z, 2 + rng.nextFloat() * 2, rng.nextFloat() * 360);
        }
        for (int i = 0; i < 90; i++) {
            float x = -60 + rng.nextFloat() * 120, z = -65 + rng.nextFloat() * 95;
            place(grassL, x, z, 1.6f + rng.nextFloat() * 1.6f, rng.nextFloat() * 360);
        }
        for (int i = 0; i < 42; i++) {
            float x = -45 + rng.nextFloat() * 90, z = -50 + rng.nextFloat() * 75;
            place(flowers[rng.nextInt(3)], x, z, 1.1f + rng.nextFloat() * 0.8f, rng.nextFloat() * 360);
        }
        for (int i = 0; i < 7; i++) {
            float x = -35 + rng.nextFloat() * 70, z = -45 + rng.nextFloat() * 60;
            if (!clearOf(x, z, 0.5f)) continue;
            place(mushroom, x, z, 1.2f + rng.nextFloat(), rng.nextFloat() * 360);
        }
        // fences near the spawn meadow + campfire + tent
        for (int i = 0; i < 6; i++) place(fence, -8 + i * 1.1f, 17.5f, 2.2f, 0);
        for (int i = 0; i < 4; i++) place(fenceP, 6.5f, 14 - i * 1.1f, 2.2f, 90);
        place(campfire, 4.5f, 13.5f, 2.4f, 0);
        place(tent, -6.5f, 15.5f, 2.6f, 35);
    }

    /* ---------------- physics-linked nodes ---------------- */
    public BodyNode attachBody(Physics.Body b) {
        BodyNode n = new BodyNode();
        n.body = b;
        n.inst = new ModelInstance(boxModels[b.mat]);
        b.node = bodyNodes.size;
        bodyNodes.add(n);
        syncNode(n);
        return n;
    }

    public void detachBody(Physics.Body b) {
        if (b.node < 0 || b.node >= bodyNodes.size) return;
        BodyNode n = bodyNodes.get(b.node);
        if (n.body != b) { // find by identity fallback
            for (int i = 0; i < bodyNodes.size; i++) if (bodyNodes.get(i).body == b) { n = bodyNodes.get(i); b.node = i; break; }
        }
        bodyNodes.removeIndex(b.node);
        for (int i = 0; i < bodyNodes.size; i++) bodyNodes.get(i).body.node = i;
        b.node = -1;
    }

    private void syncNode(BodyNode n) {
        Physics.Body b = n.body;
        tmpQ.setEulerAngles(MathUtils.radDeg * b.ry, MathUtils.radDeg * b.rx, MathUtils.radDeg * b.rz);
        tmpM.set(b.pos, tmpQ, tmpV.set(b.half.x * 2, b.half.y * 2, b.half.z * 2));
        n.inst.transform.set(tmpM);
    }

    public void syncBodies() {
        for (BodyNode n : bodyNodes) syncNode(n);
    }

    /* ---------------- towers & houses ---------------- */
    private Physics.Body boxBody(int mat, float x, float y, float z, float hx, float hy, float hz,
                                 float hp, float mass, Physics.Kind kind, float ryDeg, float rxRad) {
        Physics.Body b = new Physics.Body();
        b.pos.set(x, y, z);
        b.half.set(hx, hy, hz);
        b.hp = hp; b.mass = mass; b.kind = kind;
        b.ry = ryDeg * MathUtils.degRad;
        b.rx = rxRad;
        b.sleeping = true;
        b.mat = mat;
        physics.add(b);
        attachBody(b);
        return b;
    }

    private void buildTower(float cx, float cz, int rows, int mat) {
        float bw = 1.15f, bh = 0.78f, bd = 1.15f;
        int cols = 4;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                for (int k = 0; k < cols; k++) {
                    if (r > 2 && c > 0 && c < cols - 1 && k > 0 && k < cols - 1) continue;
                    float x = cx + (c - (cols - 1) / 2f) * bw;
                    float z = cz + (k - (cols - 1) / 2f) * bd;
                    Physics.Body b = boxBody(mat, x, bh / 2 + r * bh, z, bw / 2, bh / 2, bd / 2, 34, 1.6f, Physics.Kind.BLOCK, 0, 0);
                    b.sleeping = true;
                }
            }
        }
        boxBody(MAT_WOOD, cx, rows * bh + 0.15f, cz, (cols * bw + 0.5f) / 2, 0.15f, (cols * bd + 0.5f) / 2, 60, 3, Physics.Kind.PROP, 0, 0);
        for (int sx = -1; sx <= 1; sx += 2) for (int sz = -1; sz <= 1; sz += 2) {
            boxBody(mat, cx + sx * (cols * bw / 2 - 0.2f), rows * bh + 0.7f, cz + sz * (cols * bd / 2 - 0.2f),
                0.275f, 0.4f, 0.275f, 26, 1, Physics.Kind.BLOCK, 0, 0);
        }
    }

    private float rotX(float lx, float lz, float cos, float sin) { return lx * cos + lz * sin; }
    private float rotZ(float lx, float lz, float cos, float sin) { return -lx * sin + lz * cos; }

    private void buildHouse(float px, float pz, float ry) {
        float cos = MathUtils.cos(ry), sin = MathUtils.sin(ry);
        float ryDeg = ry * MathUtils.radDeg;
        // floor
        part(px, pz, 0, 0.15f, 0, 2.3f, 0.15f, 2.1f, MAT_WOOD, 90, cos, sin, ryDeg, 0);
        // back wall
        part(px, pz, 0, 1.5f, -2.0f, 2.3f, 1.2f, 0.14f, MAT_WALL, 45, cos, sin, ryDeg, 0);
        // front wall: two segments + lintel (door gap in the middle)
        part(px, pz, -1.65f, 1.5f, 2.0f, 0.65f, 1.2f, 0.14f, MAT_WALL, 45, cos, sin, ryDeg, 0);
        part(px, pz, 1.65f, 1.5f, 2.0f, 0.65f, 1.2f, 0.14f, MAT_WALL, 45, cos, sin, ryDeg, 0);
        part(px, pz, 0, 2.42f, 2.0f, 1.0f, 0.28f, 0.14f, MAT_WALL, 40, cos, sin, ryDeg, 0);
        // side walls
        part(px, pz, -2.3f, 1.5f, 0, 0.14f, 1.2f, 2.0f, MAT_WALL, 45, cos, sin, ryDeg, 0);
        part(px, pz, 2.3f, 1.5f, 0, 0.14f, 1.2f, 2.0f, MAT_WALL, 45, cos, sin, ryDeg, 0);
        // door
        part(px, pz, 0, 0.95f, 2.02f, 0.5f, 0.95f, 0.07f, MAT_WOOD, 20, cos, sin, ryDeg, 0);
        // roof: two sloped panels
        part(px, pz, 0, 3.35f, -1.15f, 2.75f, 0.5f, 1.55f, MAT_ROOF, 40, cos, sin, ryDeg, 0.62f);
        part(px, pz, 0, 3.35f, 1.15f, 2.75f, 0.5f, 1.55f, MAT_ROOF, 40, cos, sin, ryDeg, -0.62f);
    }

    private void part(float px, float pz, float lx, float y, float lz, float hx, float hy, float hz,
                      int mat, float hp, float cos, float sin, float ryDeg, float rxRad) {
        float x = px + rotX(lx, lz, cos, sin);
        float z = pz + rotZ(lx, lz, cos, sin);
        // rotate half extents for the AABB approximation when the house is turned
        float ex = hx, ez = hz;
        if (Math.abs(sin) > 0.7f) { ex = hz; ez = hx; }
        Physics.Body b = boxBody(mat, x, y, z, ex, hy, ez, hp, 2.2f, Physics.Kind.HOUSEPART, ryDeg, rxRad);
        b.color = 0xcfc4ae;
    }

    private void buildWindmill(float px, float pz) {
        boxBody(MAT_STONE, px, 3f, pz, 1.1f, 3f, 1.1f, 70, 4, Physics.Kind.HOUSEPART, 0, 0);
        ModelBuilder mb = new ModelBuilder();
        long attrs = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates;
        mb.begin();
        MeshPartBuilder pb = mb.part("blades", GL20.GL_TRIANGLES, attrs, matTex(tex("wood_diffuse.png"), 1, 1, 1));
        for (int i = 0; i < 4; i++) {
            Matrix4 t = new Matrix4().rotate(0, 0, 1, i * 90f);
            pb.setVertexTransform(t);
            pb.box(0, 1.8f, 0, 0.5f, 3.6f, 0.07f);
        }
        pb.setVertexTransform(new Matrix4());
        Model blades = mb.end();
        loadedModels.add(blades);
        windmillBlades = new ModelInstance(blades);
        windmillHub.set(px, 6.4f, pz + 1.25f);
        windmillBlades.transform.setToTranslation(windmillHub);
    }

    private void buildClouds(ModelBuilder mb, long attrs) {
        Texture smoke = new Texture(Gdx.files.internal("particles/smoke.png"));
        smoke.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        Material cm = new Material(TextureAttribute.createDiffuse(smoke),
            new BlendingAttribute(true, GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, 0.55f),
            new DepthTestAttribute(GL20.GL_LEQUAL, false),
            ColorAttribute.createDiffuse(1, 1, 1, 1));
        mb.begin();
        MeshPartBuilder p1 = mb.part("c1", GL20.GL_TRIANGLES, attrs, cm);
        p1.rect(-9, -3, 0, 9, -3, 0, 9, 3, 0, -9, 3, 0, 0, 0, 1);
        MeshPartBuilder p2 = mb.part("c2", GL20.GL_TRIANGLES, attrs, cm);
        p2.rect(-9, 0, -3, 9, 0, -3, 9, 0, 3, -9, 0, 3, 0, 1, 0);
        Model cloud = mb.end();
        loadedModels.add(cloud);
        for (int i = 0; i < 9; i++) {
            ModelInstance inst = new ModelInstance(cloud);
            float x = -180 + rng.nextFloat() * 360, z = -200 + rng.nextFloat() * 320;
            inst.transform.setToTranslation(x, 42 + rng.nextFloat() * 16, z);
            float sc = 1.6f + rng.nextFloat() * 2.2f;
            inst.transform.scale(sc, sc, sc);
            clouds.add(inst);
        }
    }

    /* ---------------- per-frame ---------------- */
    public void update(float dt) {
        // windmill blades
        if (windmillBlades != null) {
            windmillAngle += dt * 35f;
            windmillBlades.transform.setToTranslation(windmillHub);
            windmillBlades.transform.rotate(0, 0, 1, windmillAngle);
        }
        // clouds drift
        for (ModelInstance c : clouds) {
            c.transform.getTranslation(tmpV);
            tmpV.x += dt * 0.7f;
            if (tmpV.x > 240) tmpV.x = -240;
            c.transform.setTranslation(tmpV);
        }
        // falling trees
        for (TreeRec t : trees) {
            if (t.state != 1) continue;
            t.fallT += dt / 1.15f;
            float ang = Math.min(1, t.fallT) * 88f;
            tmpM.setToTranslation(t.base);
            tmpM.rotate(t.fallAxis, ang);
            tmpM.scale(t.scale, t.scale, t.scale);
            t.inst.transform.set(tmpM);
            if (t.fallT >= 1) t.state = 2;
        }
    }

    /** Explosion-style tree damage; fromDir = direction away from blast center. */
    public void damageTrees(Vector3 center, float radius, float dmg, Vector3 fromDir) {
        for (TreeRec t : trees) {
            if (t.state != 0) continue;
            float d = t.base.dst(center);
            if (d > radius + 1.5f) continue;
            t.hp -= dmg * Math.max(0.2f, 1f - d / (radius + 1.5f));
            if (t.hp <= 0) fellTree(t, fromDir);
        }
    }

    public void fellTree(TreeRec t, Vector3 dir) {
        if (t.state != 0) return;
        t.state = 1; t.fallT = 0;
        tmpV.set(dir.x, 0, dir.z);
        if (tmpV.len2() < 0.01f) tmpV.set(MathUtils.random(-1f, 1f), 0, MathUtils.random(-1f, 1f));
        tmpV.nor();
        // fall axis = up × fall direction
        t.fallAxis.set(tmpV).crs(Vector3.Y).nor().scl(-1);
        if (t.fallAxis.len2() < 0.01f) t.fallAxis.set(1, 0, 0);
    }

    /** Fell trees whose base is within range of point (slash). Returns count. */
    public int slashTrees(Vector3 point, float range, Vector3 dir) {
        int n = 0;
        for (TreeRec t : trees) {
            if (t.state != 0) continue;
            if (t.base.dst(point) <= range + 1.2f) { fellTree(t, dir); n++; }
        }
        return n;
    }

    /** env == null renders unlit (the shadow-map pass); otherwise the
     *  scene is lit by the given environment (sun/shadow/fog). */
    public void render(ModelBatch batch, Environment env) {
        if (env != null) {
            for (ModelInstance inst : statics) batch.render(inst, env);
            for (TreeRec t : trees) batch.render(t.inst, env);
            for (BodyNode n : bodyNodes) batch.render(n.inst, env);
            if (windmillBlades != null) batch.render(windmillBlades, env);
            for (ModelInstance c : clouds) batch.render(c, env);
        } else {
            for (ModelInstance inst : statics) batch.render(inst);
            for (TreeRec t : trees) batch.render(t.inst);
            for (BodyNode n : bodyNodes) batch.render(n.inst);
            if (windmillBlades != null) batch.render(windmillBlades);
            for (ModelInstance c : clouds) batch.render(c);
        }
    }

    public int bodyNodeCount() { return bodyNodes.size; }
    public int staticCount() { return statics.size; }

    public void dispose() {
        for (Model m : loadedModels) m.dispose();
    }
}
