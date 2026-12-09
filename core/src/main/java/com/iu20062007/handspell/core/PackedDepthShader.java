package com.iu20062007.handspell.core;

import com.badlogic.gdx.graphics.g3d.Attributes;
import com.badlogic.gdx.graphics.g3d.Renderable;
import com.badlogic.gdx.graphics.g3d.Shader;
import com.badlogic.gdx.graphics.g3d.shaders.BaseShader;
import com.badlogic.gdx.graphics.g3d.utils.DefaultShaderProvider;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;

/**
 * Packed-depth shader for the shadow-map pass (v4.5).
 *
 * Writes exactly the RGBA-packed depth that LibGDX's DefaultShader
 * shadow sampling unpacks — the same formulas as the stock depth
 * shaders (v_depth = clipZ/clipW * 0.5 + 0.5, packed with the
 * 1/255-bias correction) — while ignoring materials and environments
 * entirely.
 *
 * Used instead of LibGDX's DepthShaderProvider: DepthShader's
 * material-driven program selection throws an NPE on this game's
 * material set (its diffuse-texture setter runs for a program whose
 * combined attributes carry no diffuse TextureAttribute — reproduced
 * in the desktop smoke run, see STATUS v4.5). A material-blind shader
 * has no such interaction: every renderable in the world renders into
 * the shadow map the same way.
 */
public class PackedDepthShader extends BaseShader {
    private static final String VERT =
        "attribute vec3 a_position;\n" +
        "uniform mat4 u_projViewWorldTrans;\n" +
        "varying float v_depth;\n" +
        "void main() {\n" +
        "    vec4 pos = u_projViewWorldTrans * vec4(a_position, 1.0);\n" +
        "    v_depth = pos.z / pos.w * 0.5 + 0.5;\n" +
        "    gl_Position = pos;\n" +
        "}\n";
    private static final String FRAG =
        "varying float v_depth;\n" +
        "void main() {\n" +
        "    float depth = v_depth;\n" +
        "    const vec4 bias = vec4(1.0 / 255.0, 1.0 / 255.0, 1.0 / 255.0, 0.0);\n" +
        "    vec4 color = vec4(depth, fract(depth * 255.0), fract(depth * 65025.0), fract(depth * 16581375.0));\n" +
        "    gl_FragColor = color - (color.yzww * bias);\n" +
        "}\n";

    private final Matrix4 tmpM = new Matrix4();
    private final Renderable firstRenderable;
    private final int u_projViewWorldTrans = register(new Uniform("u_projViewWorldTrans"), new Setter() {
        @Override
        public boolean isGlobal(BaseShader shader, int inputID) { return false; }

        @Override
        public void set(BaseShader shader, int inputID, Renderable renderable, Attributes combinedAttributes) {
            tmpM.set(shader.camera.combined).mul(renderable.worldTransform);
            shader.set(inputID, tmpM);
        }
    });

    public PackedDepthShader(Renderable renderable) {
        this.firstRenderable = renderable;
    }

    @Override
    public void init() {
        if (program != null) return;
        program = new ShaderProgram(VERT, FRAG);
        if (!program.isCompiled())
            throw new IllegalArgumentException("PackedDepthShader compile failed: " + program.getLog());
        init(program, firstRenderable);
    }

    @Override
    public int compareTo(Shader other) { return 0; }

    @Override
    public boolean canRender(Renderable instance) { return true; }

    /** One shared provider; the single shader accepts every renderable. */
    public static DefaultShaderProvider provider() {
        return new DefaultShaderProvider() {
            @Override
            protected Shader createShader(Renderable renderable) {
                return new PackedDepthShader(renderable);
            }
        };
    }
}
