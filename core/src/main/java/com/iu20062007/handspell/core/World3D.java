package com.iu20062007.handspell.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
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
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Quaternion;
import com.badlogic.gdx.math.RandomXS128;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.Array;

/**
 * The world — v4.5: the OLD MAP is back (Baqer's order «رجع بس ماب قديم»).
 * The layout and look replicate the v2/v3 WebView game's world on built
 * geometry with the old textures: grass meadow with dirt paths, three
 * stone-block towers (8 / 11 / 5 rows), the ruined arch, six cottages
 * with lit windows at the old spots, the windmill at (11,-14), the pond
 * at (19,4), fences along the main path, built-geometry trees
 * (round / pine / poplar) at the old spots and clusters, and the
 * snow-capped mountain ring. The Kenney G3DJ dressing is gone.
 * Physics bodies (tower blocks, arch, house parts, crates, big rocks)
 * and the fellable-tree system are unchanged in interface.
 */
public class World3D {
    public static final int MAT_STONE = 0, MAT_STONE2 = 1, MAT_WOOD = 2, MAT_ROOF = 3,
        MAT_WALL = 4, MAT_DEBRIS = 5, MAT_ORB = 6, MAT_ICE = 7, MAT_WINDOW = 8;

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
    private final Model[] boxModels = new Model[9];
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
        // old-map landmarks, old positions (web v2/v3 layout)
        buildTower(0, -7, 8, MAT_STONE);
        buildTower(-19, -24, 11, MAT_STONE2);
        buildTower(42, -42, 5, MAT_STONE2); // third, ruined tower far out
        buildArch();
        buildHouse(-10.5f, -11, 0.65f);   // the main cottage
        buildHouse(16.5f, -7, -0.5f);
        buildHouse(-25, -11, 0.9f);
        buildHouse(9, -31, 0.15f);
        buildHouse(-7, -36, -0.3f);
        buildHouse(-48, -38, 0.4f);       // far cottage
        buildWindmill(11, -14);
        buildDressing(mb, attrs);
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
        Material[] mats = new Material[9];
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
        mats[MAT_WINDOW] = new Material(ColorAttribute.createDiffuse(1f, 0.79f, 0.4f, 1),
            ColorAttribute.createEmissive(1f, 0.6f, 0.15f, 1));
        for (int i = 0; i < 9; i++) {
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

    private void scaleUVs(Model model, float su, float sv) {
        Mesh mesh = model.meshes.get(0);
        int stride = mesh.getVertexSize() / 4;
        float[] verts = new float[mesh.getNumVertices() * stride];
        mesh.getVertices(verts);
        for (int i = 0; i < mesh.getNumVertices(); i++) {
            verts[i * stride + 6] *= su;
            verts[i * stride + 7] *= sv;
        }
        mesh.setVertices(verts);
    }

    private void buildTerrain(ModelBuilder mb, long attrs) {
        Texture grass = tex("grass_diffuse.png");
        mb.begin();
        MeshPartBuilder pb = mb.part("ground", GL20.GL_TRIANGLES, attrs, matTex(grass, 1, 1, 1));
        pb.box(0, -0.06f, 0, 460, 0.12f, 460);
        Model ground = mb.end();
        loadedModels.add(ground);
        // tile the grass UVs (box vertex layout: pos3+norm3+uv2)
        scaleUVs(ground, 110, 110);
        statics.add(new ModelInstance(ground));
        // dirt circle at spawn (old map)
        Model dirtC = mb.createCylinder(6.8f, 0.04f, 6.8f, 20, matTex(tex("dirt_diffuse.png"), 1, 1, 1), attrs);
        loadedModels.add(dirtC);
        ModelInstance di = new ModelInstance(dirtC);
        di.transform.setToTranslation(0, 0.012f, -1);
        statics.add(di);
        // dirt paths (old map): main trail to the tower + branches
        addPath(mb, attrs, 0, -8, 2.6f, 30, 0f, 7);
        addPath(mb, attrs, -6.4f, -9.5f, 2.2f, 20, 0.62f, 5);
        addPath(mb, attrs, 6.8f, -10.5f, 2.2f, 22, -0.55f, 6);
    }

    private void addPath(ModelBuilder mb, long attrs, float cx, float cz, float w, float l, float ryRad, float vRepeat) {
        mb.begin();
        MeshPartBuilder pb = mb.part("path", GL20.GL_TRIANGLES, attrs, matTex(tex("dirt_diffuse.png"), 1, 1, 1));
        pb.box(w, 0.02f, l);
        Model p = mb.end();
        loadedModels.add(p);
        scaleUVs(p, 1, vRepeat);
        ModelInstance inst = new ModelInstance(p);
        inst.transform.setToTranslation(cx, 0.012f, cz);
        inst.transform.rotate(0, 1, 0, ryRad * MathUtils.radDeg);
        statics.add(inst);
    }

    private ModelInstance placeAt(Model m, float x, float y, float z, float scale, float yawDeg) {
        ModelInstance inst = new ModelInstance(m);
        inst.transform.setToTranslation(x, y, z);
        inst.transform.rotate(0, 1, 0, yawDeg);
        inst.transform.scale(scale, scale, scale);
        statics.add(inst);
        return inst;
    }

    private void placeScaled(Model m, float x, float y, float z, float sx, float sy, float sz, float yawDeg) {
        ModelInstance inst = new ModelInstance(m);
        inst.transform.setToTranslation(x, y, z);
        inst.transform.rotate(0, 1, 0, yawDeg);
        inst.transform.scale(sx, sy, sz);
        statics.add(inst);
    }

    private boolean clearOf(float x, float z, float r) {
        // keep spawn + landmarks' surroundings readable
        float[][] keep = {{0, 10.5f, 7}, {0, -7, 6}, {-19, -24, 6}, {42, -42, 6}, {-19, -15.5f, 4},
            {-10.5f, -11, 5.5f}, {16.5f, -7, 5.5f}, {-25, -11, 5.5f}, {9, -31, 5.5f}, {-7, -36, 5.5f},
            {-48, -38, 5.5f}, {11, -14, 4.5f}, {19, 4, 7.5f}};
        for (float[] k : keep) {
            float dx = x - k[0], dz = z - k[1];
            if (dx * dx + dz * dz < (k[2] + r) * (k[2] + r)) return false;
        }
        return true;
    }

    /* ---------------- old-map dressing: trees, rocks, crates, fences, pond, mountains, flowers ---------------- */

    private void buildDressing(ModelBuilder mb, long attrs) {
        Material trunkMat = matTex(tex("bark2.png"), 1, 1, 1);
        Material canopyRound = matTex(tex("canopy.png"), 0.66f, 0.80f, 0.52f);
        Material canopyPine = matTex(tex("canopy.png"), 0.40f, 0.62f, 0.44f);
        Material canopyPoplar = matTex(tex("canopy.png"), 0.58f, 0.73f, 0.47f);
        Model[] byType = {buildRoundTree(trunkMat, canopyRound, attrs),
            buildPineTree(trunkMat, canopyPine, attrs),
            buildPoplarTree(trunkMat, canopyPoplar, attrs)};
        // near spots (old map; types cycle round / pine / poplar)
        float[][] spots = {{-6, -4}, {6.5f, -3}, {-14, -3}, {15, -6}, {-4, -16}, {5, -18},
            {-16, -14}, {17, -16}, {-9, 2}, {9, 3}, {-18, -6}, {19, -9}};
        for (int i = 0; i < spots.length; i++)
            plantTree(byType[i % 3], spots[i][0], spots[i][1], 0.95f + rng.nextFloat() * 0.4f);
        // forest clusters (old map)
        float[][] clusters = {{-31, -21}, {25, -27}, {35, -7}, {-35, -3}, {13, -41},
            {-15, -45}, {41, -31}, {-27, -33}, {30, -44}, {-40, -22}};
        for (float[] c : clusters) {
            int n = 3 + rng.nextInt(3);
            for (int i = 0; i < n; i++)
                plantTree(byType[rng.nextInt(3)], c[0] + rng.nextFloat() * 12 - 6,
                    c[1] + rng.nextFloat() * 10 - 5, 0.85f + rng.nextFloat() * 0.65f);
        }
        // lone mid-field trees (old map)
        float[][] lone = {{-13, -19}, {21, -17}, {-22, 3}, {26, 6}, {4, -22}, {-3, -27}};
        for (float[] s : lone) plantTree(byType[rng.nextInt(3)], s[0], s[1], 0.9f + rng.nextFloat() * 0.4f);
        // far clusters + far lone trees (old map v3 ring)
        float[][] farClusters = {{-58, -30}, {62, -52}, {70, 8}, {-66, -6}, {24, -68}, {-20, -72}, {52, 26}, {-52, 34}};
        for (float[] c : farClusters) {
            int n = 3 + rng.nextInt(3);
            for (int i = 0; i < n; i++)
                plantTree(byType[rng.nextInt(3)], c[0] + rng.nextFloat() * 14 - 7,
                    c[1] + rng.nextFloat() * 12 - 6, 0.9f + rng.nextFloat() * 0.7f);
        }
        float[][] farLone = {{-33, -52}, {36, -58}, {58, -34}, {-44, -58}, {12, 24}, {-16, 30}, {30, 14}};
        for (float[] s : farLone) plantTree(byType[rng.nextInt(3)], s[0], s[1], 1.0f + rng.nextFloat() * 0.45f);
        // rocks (old map rings; the big ones are physics props)
        scatterRocks(7, 9, 26, 0, -6, 0.5f, 1.1f, 0.8f);
        scatterRocks(6, 24, 46, 0, -8, 0.5f, 1.2f, 0.85f);
        scatterRocks(8, 48, 95, 0, -10, 0.6f, 1.5f, 1.0f);
        // crates (old map spots)
        float[][] crates = {{3.4f, -2.5f}, {-3.8f, -3.4f}, {2.2f, -11.5f}, {-15.5f, -20.5f}, {13, -24},
            {22, -13}, {-28, -16}, {34, -30}, {-36, -44}, {48, -56}};
        for (float[] c : crates)
            boxBody(MAT_WOOD, c[0], 0.48f, c[1], 0.475f, 0.475f, 0.475f, 18, 0.8f, Physics.Kind.PROP, 0, 0);
        buildFences(mb, attrs);
        buildPond(mb, attrs);
        buildMountains(mb, attrs);
        buildFlowersTufts(mb, attrs);
    }

    private Model buildRoundTree(Material trunkMat, Material canopyMat, long attrs) {
        ModelBuilder mb = new ModelBuilder();
        mb.begin();
        MeshPartBuilder pb = mb.part("trunk", GL20.GL_TRIANGLES, attrs, trunkMat);
        pb.setVertexTransform(new Matrix4().setToTranslation(0, 0.95f, 0));
        pb.cylinder(0.56f, 1.9f, 0.56f, 7);
        for (int i = 0; i < 3; i++) {
            float a = i / 3f * MathUtils.PI2 + 0.5f;
            Matrix4 t = new Matrix4().setToTranslation(MathUtils.cos(a) * 0.26f, 1.95f, MathUtils.sin(a) * 0.26f);
            t.rotate(new Vector3(-MathUtils.sin(a), 0, MathUtils.cos(a)), 42f);
            pb.setVertexTransform(t);
            pb.cylinder(0.15f, 1.15f, 0.15f, 5);
        }
        MeshPartBuilder pc = mb.part("canopy", GL20.GL_TRIANGLES, attrs, canopyMat);
        pc.setVertexTransform(new Matrix4().setToTranslation(0, 2.9f, 0));
        pc.sphere(2.7f, 2.3f, 2.7f, 10, 8);
        pc.setVertexTransform(new Matrix4().setToTranslation(0.85f, 2.5f, 0.5f));
        pc.sphere(2.0f, 1.8f, 2.0f, 9, 7);
        pc.setVertexTransform(new Matrix4().setToTranslation(-0.8f, 3.35f, -0.55f));
        pc.sphere(1.9f, 1.7f, 1.9f, 9, 7);
        Model m = mb.end();
        loadedModels.add(m);
        return m;
    }

    private Model buildPineTree(Material trunkMat, Material canopyMat, long attrs) {
        ModelBuilder mb = new ModelBuilder();
        mb.begin();
        MeshPartBuilder pb = mb.part("trunk", GL20.GL_TRIANGLES, attrs, trunkMat);
        pb.setVertexTransform(new Matrix4().setToTranslation(0, 0.95f, 0));
        pb.cylinder(0.56f, 1.9f, 0.56f, 7);
        MeshPartBuilder pc = mb.part("canopy", GL20.GL_TRIANGLES, attrs, canopyMat);
        pc.setVertexTransform(new Matrix4().setToTranslation(0, 2.15f, 0));
        pc.cone(3.1f, 1.95f, 3.1f, 9);
        pc.setVertexTransform(new Matrix4().setToTranslation(0, 3.2f, 0));
        pc.cone(2.42f, 1.95f, 2.42f, 9);
        pc.setVertexTransform(new Matrix4().setToTranslation(0, 4.25f, 0));
        pc.cone(1.74f, 1.95f, 1.74f, 9);
        Model m = mb.end();
        loadedModels.add(m);
        return m;
    }

    private Model buildPoplarTree(Material trunkMat, Material canopyMat, long attrs) {
        ModelBuilder mb = new ModelBuilder();
        mb.begin();
        MeshPartBuilder pb = mb.part("trunk", GL20.GL_TRIANGLES, attrs, trunkMat);
        pb.setVertexTransform(new Matrix4().setToTranslation(0, 0.95f, 0));
        pb.cylinder(0.56f, 1.9f, 0.56f, 7);
        MeshPartBuilder pc = mb.part("canopy", GL20.GL_TRIANGLES, attrs, canopyMat);
        pc.setVertexTransform(new Matrix4().setToTranslation(0, 3.5f, 0));
        pc.cylinder(1.5f, 3.7f, 1.5f, 8);
        pc.setVertexTransform(new Matrix4().setToTranslation(0, 6.0f, 0));
        pc.cone(1.2f, 1.5f, 1.2f, 8);
        Model m = mb.end();
        loadedModels.add(m);
        return m;
    }

    private void plantTree(Model m, float x, float z, float sc) {
        ModelInstance inst = new ModelInstance(m);
        inst.transform.setToTranslation(x, 0, z);
        inst.transform.rotate(0, 1, 0, rng.nextFloat() * 360);
        inst.transform.scale(sc, sc, sc);
        TreeRec t = new TreeRec();
        t.inst = inst; t.base.set(x, 0, z); t.scale = sc; t.yaw = 0; t.hp = 26 + rng.nextFloat() * 10;
        trees.add(t);
    }

    private void scatterRocks(int count, float rMin, float rMax, float cx, float cz,
                              float sMin, float sMax, float bodyOver) {
        for (int i = 0; i < count; i++) {
            float s = sMin + rng.nextFloat() * (sMax - sMin);
            float a = rng.nextFloat() * MathUtils.PI2, rr = rMin + rng.nextFloat() * (rMax - rMin);
            float x = cx + MathUtils.cos(a) * rr, z = cz + MathUtils.sin(a) * rr * 0.8f;
            if (!clearOf(x, z, 1)) continue;
            if (s > bodyOver) {
                boxBody(MAT_STONE, x, s * 0.55f, z, s * 0.8f, s * 0.8f, s * 0.8f, 50, 2.5f, Physics.Kind.PROP, 0, 0);
            } else {
                placeAt(boxModels[MAT_STONE], x, s * 0.4f, z, s * 1.7f, rng.nextFloat() * 360);
            }
        }
    }

    private void buildFences(ModelBuilder mb, long attrs) {
        // one merged model: posts + rails along both sides of the main path
        mb.begin();
        MeshPartBuilder pb = mb.part("fence", GL20.GL_TRIANGLES, attrs, matTex(tex("wood_diffuse.png"), 1, 1, 1));
        float[] railY = {0.32f, 0.68f};
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 9; i++) {
                float z = 3.5f - i * 2.3f, x = side * 2.1f + MathUtils.sin(i * 1.3f) * 0.14f;
                pb.setVertexTransform(new Matrix4().setToTranslation(x, 0.47f, z));
                pb.box(0.13f, 0.95f, 0.13f);
                if (i < 8) for (float ry2 : railY) {
                    pb.setVertexTransform(new Matrix4().setToTranslation(x + side * 0.02f, ry2, z - 1.15f));
                    pb.box(0.07f, 0.11f, 2.35f);
                }
            }
        }
        Model fence = mb.end();
        loadedModels.add(fence);
        statics.add(new ModelInstance(fence));
    }

    private void buildPond(ModelBuilder mb, long attrs) {
        Model floor = mb.createCylinder(11.2f, 0.1f, 11.2f, 20,
            new Material(ColorAttribute.createDiffuse(0.08f, 0.25f, 0.36f, 1)), attrs);
        loadedModels.add(floor);
        ModelInstance fi = new ModelInstance(floor);
        fi.transform.setToTranslation(19, 0.02f, 4);
        statics.add(fi);
        Material waterMat = new Material(ColorAttribute.createDiffuse(0.16f, 0.45f, 0.68f, 1),
            ColorAttribute.createEmissive(0.02f, 0.07f, 0.10f, 1));
        Model water = mb.createCylinder(11.0f, 0.06f, 11.0f, 20, waterMat, attrs);
        loadedModels.add(water);
        ModelInstance wi = new ModelInstance(water);
        wi.transform.setToTranslation(19, 0.06f, 4);
        statics.add(wi);
        for (int i = 0; i < 13; i++) { // rim stones
            float a = i / 13f * MathUtils.PI2, s = 0.35f + rng.nextFloat() * 0.25f;
            placeAt(boxModels[MAT_STONE], 19 + MathUtils.cos(a) * 5.8f, s * 0.4f,
                4 + MathUtils.sin(a) * 5.8f, s * 1.8f, rng.nextFloat() * 360);
        }
    }

    private void buildMountains(ModelBuilder mb, long attrs) {
        Model hill = mb.createCone(2, 1, 2, 7, new Material(ColorAttribute.createDiffuse(0.44f, 0.57f, 0.39f, 1)), attrs);
        Model rock = mb.createCone(2, 1, 2, 7, new Material(ColorAttribute.createDiffuse(0.55f, 0.56f, 0.59f, 1)), attrs);
        Model snow = mb.createCone(2, 1, 2, 7, new Material(ColorAttribute.createDiffuse(0.91f, 0.94f, 0.96f, 1)), attrs);
        loadedModels.add(hill); loadedModels.add(rock); loadedModels.add(snow);
        for (int i = 0; i < 13; i++) {
            float a = i / 13f * MathUtils.PI2 + (rng.nextFloat() * 0.4f - 0.2f);
            float rr = 172 + rng.nextFloat() * 40;
            float hx = MathUtils.cos(a) * rr, hz = MathUtils.sin(a) * rr - 14;
            float hh = 16 + rng.nextFloat() * 18, hr = 22 + rng.nextFloat() * 16;
            float yaw = rng.nextFloat() * 180;
            placeScaled(rng.nextFloat() > 0.45f ? hill : rock, hx, hh / 2 - 0.5f, hz, hr, hh, hr, yaw);
            if (hh > 19) placeScaled(snow, hx, hh - hh * 0.21f - 0.5f, hz, hr * 0.42f, hh * 0.42f, hr * 0.42f, yaw);
        }
    }

    private void buildFlowersTufts(ModelBuilder mb, long attrs) {
        // old meadow dressing: colored flower heads + grass tuft cones,
        // scattered as light individual instances near the play area
        int[] flowerCols = {0xff5d8f, 0xffd23a, 0xffffff, 0xb48cff, 0xff8c3a};
        for (int col : flowerCols) {
            float r = ((col >> 16) & 0xff) / 255f, g = ((col >> 8) & 0xff) / 255f, b = (col & 0xff) / 255f;
            Model fm = mb.createSphere(0.18f, 0.18f, 0.18f, 6, 5,
                new Material(ColorAttribute.createDiffuse(r, g, b, 1)), attrs);
            loadedModels.add(fm);
            for (int i = 0; i < 12; i++) {
                float a = rng.nextFloat() * MathUtils.PI2, rr = 3.5f + rng.nextFloat() * 42;
                placeAt(fm, MathUtils.cos(a) * rr, 0.16f, -6 + MathUtils.sin(a) * rr * 0.8f, 1, rng.nextFloat() * 360);
            }
        }
        Model tuft = mb.createCone(0.18f, 0.34f, 0.18f, 4,
            new Material(ColorAttribute.createDiffuse(0.55f, 0.75f, 0.45f, 1)), attrs);
        loadedModels.add(tuft);
        for (int i = 0; i < 70; i++) {
            float a = rng.nextFloat() * MathUtils.PI2, rr = 2.5f + (float) Math.pow(rng.nextFloat(), 0.7) * 43;
            ModelInstance inst = placeAt(tuft, MathUtils.cos(a) * rr, 0.15f, -6 + MathUtils.sin(a) * rr * 0.85f,
                0.8f + rng.nextFloat() * 1.1f, rng.nextFloat() * 360);
            inst.transform.rotate(1, 0, 0, (rng.nextFloat() - 0.5f) * 12f);
        }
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

    /* ---------------- towers, arch & houses ---------------- */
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

    /** The ruined arch near the second tower (old map, destructible). */
    private void buildArch() {
        for (int s = -1; s <= 1; s += 2) {
            for (int r = 0; r < 4; r++) {
                boxBody(MAT_STONE2, -19 + s * 2.2f, 0.36f + r * 0.72f, -15.5f, 0.5f, 0.36f, 0.5f, 30, 1.4f, Physics.Kind.BLOCK, 0, 0);
            }
        }
        boxBody(MAT_STONE2, -19, 3.2f, -15.5f, 2.8f, 0.3f, 0.55f, 44, 2.4f, Physics.Kind.PROP, 0, 0);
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
        // lit windows (the old cottages' signature) — front pair, back, side
        part(px, pz, -1.65f, 1.6f, 2.16f, 0.4f, 0.4f, 0.05f, MAT_WINDOW, 45, cos, sin, ryDeg, 0);
        part(px, pz, 1.65f, 1.6f, 2.16f, 0.4f, 0.4f, 0.05f, MAT_WINDOW, 45, cos, sin, ryDeg, 0);
        part(px, pz, 1.65f, 1.6f, -2.16f, 0.4f, 0.4f, 0.05f, MAT_WINDOW, 45, cos, sin, ryDeg, 0);
        part(px, pz, -2.42f, 1.6f, 0, 0.05f, 0.4f, 0.4f, MAT_WINDOW, 45, cos, sin, ryDeg, 0);
        // roof: two sloped panels
        part(px, pz, 0, 3.35f, -1.15f, 2.75f, 0.5f, 1.55f, MAT_ROOF, 40, cos, sin, ryDeg, 0.62f);
        part(px, pz, 0, 3.35f, 1.15f, 2.75f, 0.5f, 1.55f, MAT_ROOF, 40, cos, sin, ryDeg, -0.62f);
        // chimney (old cottage)
        part(px, pz, 1.2f, 4.35f, -0.7f, 0.28f, 0.65f, 0.28f, MAT_STONE, 40, cos, sin, ryDeg, 0);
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
        // physics core (hidden inside the visual cylinder below)
        boxBody(MAT_STONE, px, 3f, pz, 1.1f, 3f, 1.1f, 70, 4, Physics.Kind.HOUSEPART, 0, 0);
        long attrs = VertexAttributes.Usage.Position | VertexAttributes.Usage.Normal | VertexAttributes.Usage.TextureCoordinates;
        // old-map look: wall-textured round body, cone roof, wooden balcony
        Model bodyM = new ModelBuilder().createCylinder(3.3f, 6.4f, 3.3f, 10, matTex(tex("wall_diffuse.png"), 1, 1, 1), attrs);
        loadedModels.add(bodyM);
        ModelInstance bodyI = new ModelInstance(bodyM);
        bodyI.transform.setToTranslation(px, 3.2f, pz);
        statics.add(bodyI);
        Model roofM = new ModelBuilder().createCone(4.2f, 1.7f, 4.2f, 10, matTex(tex("roof_diffuse.png"), 1, 1, 1), attrs);
        loadedModels.add(roofM);
        ModelInstance roofI = new ModelInstance(roofM);
        roofI.transform.setToTranslation(px, 7.25f, pz);
        statics.add(roofI);
        Model balcM = new ModelBuilder().createCylinder(4.1f, 0.14f, 4.1f, 10, matTex(tex("wood_diffuse.png"), 1, 1, 1), attrs);
        loadedModels.add(balcM);
        ModelInstance balcI = new ModelInstance(balcM);
        balcI.transform.setToTranslation(px, 4.6f, pz);
        statics.add(balcI);
        // rotating blades
        ModelBuilder mb = new ModelBuilder();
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
        windmillHub.set(px, 6.1f, pz + 1.78f);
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
        for (int i = 0; i < 14; i++) {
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

    /** env == null renders unlit; otherwise the scene is lit by the
     *  given environment (sun/shadow/fog). */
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

    /** Shadow-map pass content: everything except the clouds (their
     *  transparent quads would stamp rectangular blobs into the depth
     *  map). Rendered with the depth batch; materials/env don't apply. */
    public void renderDepth(ModelBatch batch) {
        for (ModelInstance inst : statics) batch.render(inst);
        for (TreeRec t : trees) batch.render(t.inst);
        for (BodyNode n : bodyNodes) batch.render(n.inst);
        if (windmillBlades != null) batch.render(windmillBlades);
    }

    public int bodyNodeCount() { return bodyNodes.size; }
    public int staticCount() { return statics.size; }

    public void dispose() {
        for (Model m : loadedModels) m.dispose();
    }
}
