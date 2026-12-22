package dev.lich.ichor.gl;

import dev.lich.ichor.vk.Renderer;

import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.LinkedHashSet;
import java.util.Set;

import static dev.lich.ichor.gl.GLC.*;
import static dev.lich.ichor.gl.Textures.address;

/**
 * The OpenGL functions the game calls, by the names and signatures of LWJGL 3 and of Lich's LWJGL 2 mirrors:
 * {@code GlRedirect} sends every call whose name and descriptor match a public static method here, whatever
 * class it named. State-changing functions are also recorded into the display list being compiled.
 *
 * <p>Only the thread that renders may call these, as only it had the OpenGL context.
 */
@SuppressWarnings("unused")
public final class GL {
    public static final State state = new State();
    /** Null until the window exists. */
    public static Renderer renderer;

    private static final float[] scratch = new float[16];
    private static final float[] scratch2 = new float[16];
    private static final float[] values = new float[16];
    /** {@link #vec4}'s array outside display lists. */
    private static final float[] vec4 = new float[4];
    /** {@link #gluPerspective}'s matrix outside display lists. */
    private static final float[] perspective = new float[16];
    private static final java.util.ArrayDeque<State.Saved> attributeStack = new java.util.ArrayDeque<>();
    private static int listBase;

    private GL() {
    }

    // ================================================================================================ identity

    /** What ContextCapabilities reports true (Lich builds it from these names). */
    public static Set<String> capabilities() {
        Set<String> names = new LinkedHashSet<>();
        for (String version : new String[]{"OpenGL11", "OpenGL12", "OpenGL13", "OpenGL14"}) {
            names.add(version);
        }
        names.addAll(extensions());
        return names;
    }

    private static Set<String> extensions() {
        Set<String> names = new LinkedHashSet<>();
        names.add("GL_ARB_multitexture");
        names.add("GL_ARB_texture_env_combine");
        names.add("GL_EXT_texture_env_combine");
        names.add("GL_ARB_texture_env_add");
        names.add("GL_EXT_blend_func_separate");
        names.add("GL_EXT_blend_subtract");
        names.add("GL_EXT_blend_minmax");
        names.add("GL_EXT_rescale_normal");
        names.add("GL_ARB_texture_non_power_of_two");
        names.add("GL_ARB_texture_border_clamp");
        names.add("GL_ARB_texture_mirrored_repeat");
        names.add("GL_EXT_texture_lod_bias");
        names.add("GL_SGIS_texture_edge_clamp");
        // Framebuffer objects (Framebuffers), which mods draw images into; the game's OpenGlHelper doesn't see it.
        names.add("GL_EXT_framebuffer_object");
        // GLSL programs (Programs), translated for Vulkan; the version stays 1.4, so mods see the ARB extensions only.
        if (Programs.available()) {
            names.add("GL_ARB_shader_objects");
            names.add("GL_ARB_vertex_shader");
            names.add("GL_ARB_fragment_shader");
            names.add("GL_ARB_shading_language_100");
        }
        // Not GL_NV_fog_distance, though the shaders can do radial fog (glFogi(GL_FOG_DISTANCE_MODE_NV)): the game
        // switches to it only on NVIDIA, so leaving it out makes the game look the way AMD, Intel and Apple draw it
        // on OpenGL, with fog measured along the view axis.
        if (renderer == null || renderer.gpu.anisotropy) {
            names.add("GL_EXT_texture_filter_anisotropic");
        }
        return names;
    }

    public static String glGetString(int name) {
        return switch (name) {
            case GL_VENDOR -> "Ichor";
            case GL_RENDERER -> renderer == null ? "Ichor" : renderer.gpu.name + " (Ichor, Vulkan)";
            case GL_VERSION -> "1.4.0 Ichor" + (renderer == null ? "" : " on " + renderer.gpu.driver);
            case GL_EXTENSIONS -> String.join(" ", extensions());
            case GL_SHADING_LANGUAGE_VERSION -> Programs.available() ? "1.20 Ichor" : "";
            default -> null;
        };
    }

    public static int glGetError() {
        return GL_NO_ERROR;
    }

    public static void glFlush() {
    }

    public static void glFinish() {
    }

    public static void glHint(int target, int mode) {
    }

    // ================================================================================================ capabilities

    public static void glEnable(int cap) {
        if (Geometry.compiling != null && Geometry.record(() -> setCap(cap, true))) {
            return;
        }
        setCap(cap, true);
    }

    public static void glDisable(int cap) {
        if (Geometry.compiling != null && Geometry.record(() -> setCap(cap, false))) {
            return;
        }
        setCap(cap, false);
    }

    public static boolean glIsEnabled(int cap) {
        State s = state;
        return switch (cap) {
            case GL_ALPHA_TEST -> s.alphaTest;
            case GL_BLEND -> s.blend;
            case GL_DEPTH_TEST -> s.depthTest;
            case GL_CULL_FACE -> s.cullFace;
            case GL_LIGHTING -> s.lighting;
            case GL_COLOR_MATERIAL -> s.colorMaterial;
            case GL_FOG -> s.fog;
            case GL_NORMALIZE -> s.normalize;
            case GL_RESCALE_NORMAL -> s.rescaleNormal;
            case GL_POLYGON_OFFSET_FILL -> s.polygonOffsetFill;
            case GL_POLYGON_OFFSET_LINE -> s.polygonOffsetLine;
            case GL_SCISSOR_TEST -> s.scissorTest;
            case GL_COLOR_LOGIC_OP -> s.colorLogicOp;
            case GL_STENCIL_TEST -> s.stencilTest;
            case GL_TEXTURE_2D -> s.texture2D[s.activeTexture];
            case GL_TEXTURE_GEN_S, GL_TEXTURE_GEN_T, GL_TEXTURE_GEN_R, GL_TEXTURE_GEN_Q -> s.texGen[s.activeTexture][cap - GL_TEXTURE_GEN_S];
            case GL_VERTEX_ARRAY -> Geometry.vertex.enabled;
            case GL_COLOR_ARRAY -> Geometry.color.enabled;
            case GL_NORMAL_ARRAY -> Geometry.normal.enabled;
            case GL_TEXTURE_COORD_ARRAY -> Geometry.texCoordArray().enabled;
            default -> cap >= GL_LIGHT0 && cap < GL_LIGHT0 + 8 && s.light[cap - GL_LIGHT0];
        };
    }

    static void setCap(int cap, boolean on) {
        State s = state;
        switch (cap) {
            case GL_ALPHA_TEST -> {
                if (s.alphaTest != on) {
                    s.alphaTest = on;
                    s.uniformDirty = true;
                }
            }
            case GL_BLEND -> {
                if (s.blend != on) {
                    s.blend = on;
                    s.pipelineDirty = true;
                }
            }
            case GL_DEPTH_TEST -> {
                if (s.depthTest != on) {
                    s.depthTest = on;
                    s.pipelineDirty = true;
                }
            }
            case GL_CULL_FACE -> {
                if (s.cullFace != on) {
                    s.cullFace = on;
                    s.pipelineDirty = true;
                }
            }
            case GL_COLOR_LOGIC_OP -> {
                if (s.colorLogicOp != on) {
                    s.colorLogicOp = on;
                    s.pipelineDirty = true;
                }
            }
            case GL_POLYGON_OFFSET_FILL -> {
                if (s.polygonOffsetFill != on) {
                    s.polygonOffsetFill = on;
                    s.pipelineDirty = true;
                }
            }
            case GL_POLYGON_OFFSET_LINE -> {
                if (s.polygonOffsetLine != on) {
                    s.polygonOffsetLine = on;
                    s.pipelineDirty = true;
                }
            }
            case GL_LIGHTING -> {
                if (s.lighting != on) {
                    s.lighting = on;
                    s.uniformDirty = true;
                }
            }
            case GL_COLOR_MATERIAL -> {
                if (s.colorMaterial != on) {
                    s.colorMaterial = on;
                    s.uniformDirty = true;
                }
            }
            case GL_FOG -> {
                if (s.fog != on) {
                    s.fog = on;
                    s.uniformDirty = true;
                }
            }
            case GL_NORMALIZE -> {
                traceCall("normalize " + on);
                s.normalize = on;
                s.uniformDirty = true;
            }
            case GL_RESCALE_NORMAL -> {
                traceCall("rescaleNormal " + on);
                s.rescaleNormal = on;
                s.uniformDirty = true;
            }
            case GL_SCISSOR_TEST -> {
                if (s.scissorTest != on) {
                    s.scissorTest = on;
                    s.scissorDirty = true;
                }
            }
            case GL_STENCIL_TEST -> s.stencilTest = on;
            case GL_TEXTURE_2D -> {
                if (s.texture2D[s.activeTexture] != on) {
                    s.texture2D[s.activeTexture] = on;
                    s.uniformDirty = true;
                }
            }
            case GL_TEXTURE_GEN_S, GL_TEXTURE_GEN_T, GL_TEXTURE_GEN_R, GL_TEXTURE_GEN_Q -> {
                s.texGen[s.activeTexture][cap - GL_TEXTURE_GEN_S] = on;
                s.uniformDirty = true;
            }
            default -> {
                if (cap >= GL_LIGHT0 && cap < GL_LIGHT0 + 8) {
                    s.light[cap - GL_LIGHT0] = on;
                    s.uniformDirty = true;
                }
            }
        }
    }

    // ================================================================================================ per-fragment state

    public static void glAlphaFunc(int func, float ref) {
        if (Geometry.compiling != null && Geometry.record(() -> alphaFunc(func, ref))) {
            return;
        }
        alphaFunc(func, ref);
    }

    private static void alphaFunc(int func, float ref) {
        State s = state;
        if (s.alphaFunc != func || s.alphaRef != ref) {
            s.alphaFunc = func;
            s.alphaRef = ref;
            s.uniformDirty = true;
        }
    }

    public static void glBlendFunc(int src, int dst) {
        glBlendFuncSeparate(src, dst, src, dst);
    }

    public static void glBlendFuncSeparate(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        if (Geometry.compiling != null && Geometry.record(() -> blendFunc(srcRgb, dstRgb, srcAlpha, dstAlpha))) {
            return;
        }
        blendFunc(srcRgb, dstRgb, srcAlpha, dstAlpha);
    }

    public static void glBlendFuncSeparateEXT(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        glBlendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
    }

    private static void blendFunc(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
        State s = state;
        if (s.blendSrcRgb != srcRgb || s.blendDstRgb != dstRgb || s.blendSrcAlpha != srcAlpha || s.blendDstAlpha != dstAlpha) {
            s.blendSrcRgb = srcRgb;
            s.blendDstRgb = dstRgb;
            s.blendSrcAlpha = srcAlpha;
            s.blendDstAlpha = dstAlpha;
            s.pipelineDirty = true;
        }
    }

    public static void glBlendEquation(int mode) {
        if (Geometry.compiling != null && Geometry.record(() -> blendEquation(mode))) {
            return;
        }
        blendEquation(mode);
    }

    public static void glBlendEquationEXT(int mode) {
        glBlendEquation(mode);
    }

    private static void blendEquation(int mode) {
        if (state.blendEquation != mode) {
            state.blendEquation = mode;
            state.pipelineDirty = true;
        }
    }

    public static void glBlendColor(float r, float g, float b, float a) {
        Textures.report("glBlendColor");
    }

    public static void glDepthFunc(int func) {
        if (Geometry.compiling != null && Geometry.record(() -> depthFunc(func))) {
            return;
        }
        depthFunc(func);
    }

    private static void depthFunc(int func) {
        if (state.depthFunc != func) {
            state.depthFunc = func;
            state.pipelineDirty = true;
        }
    }

    public static void glDepthMask(boolean flag) {
        if (Geometry.compiling != null && Geometry.record(() -> depthMask(flag))) {
            return;
        }
        depthMask(flag);
    }

    private static void depthMask(boolean flag) {
        if (state.depthMask != flag) {
            state.depthMask = flag;
            state.pipelineDirty = true;
        }
    }

    public static void glColorMask(boolean r, boolean g, boolean b, boolean a) {
        if (Geometry.compiling != null && Geometry.record(() -> colorMask(r, g, b, a))) {
            return;
        }
        colorMask(r, g, b, a);
    }

    private static void colorMask(boolean r, boolean g, boolean b, boolean a) {
        State s = state;
        if (s.maskRed != r || s.maskGreen != g || s.maskBlue != b || s.maskAlpha != a) {
            s.maskRed = r;
            s.maskGreen = g;
            s.maskBlue = b;
            s.maskAlpha = a;
            s.pipelineDirty = true;
        }
    }

    public static void glLogicOp(int op) {
        if (Geometry.compiling != null && Geometry.record(() -> {
            state.logicOp = op;
            state.pipelineDirty = true;
        })) {
            return;
        }
        state.logicOp = op;
        state.pipelineDirty = true;
    }

    public static void glClearColor(float r, float g, float b, float a) {
        float[] c = state.clearColor;
        c[0] = r;
        c[1] = g;
        c[2] = b;
        c[3] = a;
    }

    public static void glClearDepth(double depth) {
        state.clearDepth = (float) depth;
    }

    public static void glClear(int mask) {
        if (Geometry.compiling != null && Geometry.record(() -> clear(mask))) {
            return;
        }
        clear(mask);
    }

    private static void clear(int mask) {
        if (renderer == null) {
            return;
        }
        State s = state;
        boolean color = (mask & GL_COLOR_BUFFER_BIT) != 0;
        boolean depth = (mask & GL_DEPTH_BUFFER_BIT) != 0;
        boolean anyChannel = s.maskRed || s.maskGreen || s.maskBlue || s.maskAlpha;
        boolean everyChannel = s.maskRed && s.maskGreen && s.maskBlue && s.maskAlpha;
        if (color && anyChannel && !everyChannel) {
            renderer.clear(false, depth);
            maskedColorClear();
        } else {
            renderer.clear(color, depth);
        }
    }

    /**
     * A colour clear through a partial glColorMask. OpenGL's clear writes only the channels the mask lets through
     * (VoxelMap without framebuffer objects clears only the alpha, then blends its minimap against it), Vulkan's
     * attachment clear writes all four. So it's drawn instead: a quad over the whole window in the clear colour,
     * with the colour mask and scissor box as they are and every other test, texture and blend off, as a clear
     * ignores them; the state is put back after.
     */
    private static void maskedColorClear() {
        State s = state;
        State.Saved saved = s.save(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_CURRENT_BIT
                | GL_POLYGON_BIT | GL_LIGHTING_BIT | GL_FOG_BIT | GL_VIEWPORT_BIT | GL_TEXTURE_BIT | GL_TRANSFORM_BIT);
        s.alphaTest = false;
        s.blend = false;
        s.colorLogicOp = false;
        s.depthTest = false;
        s.depthMask = false;
        s.stencilTest = false;
        s.cullFace = false;
        s.polygonOffsetFill = false;
        s.polygonMode = GL_FILL;
        s.lighting = false;
        s.fog = false;
        java.util.Arrays.fill(s.texture2D, false);
        for (int i = 0; i < 4; i++) {
            s.color[i] = Math.max(0f, Math.min(1f, s.clearColor[i]));
        }
        s.everythingDirty();
        viewport(0, 0, renderer.targetWidth(), renderer.targetHeight());
        s.matrixMode = GL_PROJECTION;
        s.currentStack().push();
        loadIdentity();
        s.matrixMode = GL_MODELVIEW;
        s.currentStack().push();
        loadIdentity();
        glRectf(-1f, -1f, 1f, 1f);
        popMatrix();
        s.matrixMode = GL_PROJECTION;
        popMatrix();
        s.restore(saved);
    }

    public static void glStencilFunc(int func, int ref, int mask) {
    }

    public static void glStencilOp(int fail, int zfail, int zpass) {
    }

    public static void glStencilMask(int mask) {
    }

    public static void glClearStencil(int s) {
    }

    // ================================================================================================ rasterization

    public static void glCullFace(int mode) {
        if (Geometry.compiling != null && Geometry.record(() -> cullFace(mode))) {
            return;
        }
        cullFace(mode);
    }

    private static void cullFace(int mode) {
        if (state.cullFaceMode != mode) {
            state.cullFaceMode = mode;
            state.pipelineDirty = true;
        }
    }

    public static void glFrontFace(int mode) {
        if (Geometry.compiling != null && Geometry.record(() -> {
            state.frontFace = mode;
            state.pipelineDirty = true;
        })) {
            return;
        }
        state.frontFace = mode;
        state.pipelineDirty = true;
    }

    public static void glPolygonMode(int face, int mode) {
        if (Geometry.compiling != null && Geometry.record(() -> {
            state.polygonMode = mode;
            state.pipelineDirty = true;
        })) {
            return;
        }
        state.polygonMode = mode;
        state.pipelineDirty = true;
    }

    public static void glPolygonOffset(float factor, float units) {
        if (Geometry.compiling != null && Geometry.record(() -> polygonOffset(factor, units))) {
            return;
        }
        polygonOffset(factor, units);
    }

    private static void polygonOffset(float factor, float units) {
        state.polygonOffsetFactor = factor;
        state.polygonOffsetUnits = units;
        state.depthBiasDirty = true;
    }

    public static void glLineWidth(float width) {
        if (Geometry.compiling != null && Geometry.record(() -> {
            state.lineWidth = width;
            state.lineWidthDirty = true;
        })) {
            return;
        }
        state.lineWidth = width;
        state.lineWidthDirty = true;
    }

    public static void glPointSize(float size) {
    }

    public static void glShadeModel(int mode) {
        state.shadeModel = mode;
    }

    public static void glViewport(int x, int y, int width, int height) {
        if (Geometry.compiling != null && Geometry.record(() -> viewport(x, y, width, height))) {
            return;
        }
        viewport(x, y, width, height);
    }

    private static void viewport(int x, int y, int width, int height) {
        State s = state;
        if (s.viewportX != x || s.viewportY != y || s.viewportWidth != width || s.viewportHeight != height) {
            s.viewportX = x;
            s.viewportY = y;
            s.viewportWidth = width;
            s.viewportHeight = height;
            s.viewportDirty = true;
        }
    }

    public static void glDepthRange(double near, double far) {
        state.depthNear = (float) Math.max(0, Math.min(1, near));
        state.depthFar = (float) Math.max(0, Math.min(1, far));
        state.viewportDirty = true;
    }

    public static void glScissor(int x, int y, int width, int height) {
        State s = state;
        s.scissorX = x;
        s.scissorY = y;
        s.scissorWidth = width;
        s.scissorHeight = height;
        s.scissorDirty = true;
    }

    // ================================================================================================ matrices

    public static void glMatrixMode(int mode) {
        if (Geometry.compiling != null && Geometry.record(() -> state.matrixMode = mode)) {
            return;
        }
        state.matrixMode = mode;
    }

    public static void glLoadIdentity() {
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.IDENTITY, null))) {
            return;
        }
        loadIdentity();
    }

    static void loadIdentity() {
        Mat4.identity(state.currentStack().top);
        state.matrixChanged();
    }

    public static void glPushMatrix() {
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.PUSH, null))) {
            return;
        }
        state.currentStack().push();
    }

    public static void glPopMatrix() {
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.POP, null))) {
            return;
        }
        popMatrix();
    }

    static void popMatrix() {
        if (state.currentStack().pop()) {
            state.matrixChanged();
        }
    }

    public static void glTranslatef(float x, float y, float z) {
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.TRANSLATE, new float[]{x, y, z}))) {
            return;
        }
        translate(x, y, z);
    }

    public static void glTranslated(double x, double y, double z) {
        glTranslatef((float) x, (float) y, (float) z);
    }

    static void translate(float x, float y, float z) {
        Mat4.translate(state.currentStack().top, x, y, z);
        state.matrixChanged();
    }

    public static void glScalef(float x, float y, float z) {
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.SCALE, new float[]{x, y, z}))) {
            return;
        }
        scale(x, y, z);
    }

    public static void glScaled(double x, double y, double z) {
        glScalef((float) x, (float) y, (float) z);
    }

    static void scale(float x, float y, float z) {
        Mat4.scale(state.currentStack().top, x, y, z);
        state.matrixChanged();
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.ROTATE, new float[]{angle, x, y, z}))) {
            return;
        }
        rotate(angle, x, y, z);
    }

    public static void glRotated(double angle, double x, double y, double z) {
        glRotatef((float) angle, (float) x, (float) y, (float) z);
    }

    static void rotate(float angle, float x, float y, float z) {
        Mat4.rotate(state.currentStack().top, angle, x, y, z, scratch);
        state.matrixChanged();
    }

    public static void glOrtho(double left, double right, double bottom, double top, double near, double far) {
        if (Geometry.compiling != null && Geometry.record(() -> ortho(left, right, bottom, top, near, far))) {
            return;
        }
        ortho(left, right, bottom, top, near, far);
    }

    private static void ortho(double left, double right, double bottom, double top, double near, double far) {
        Mat4.ortho(state.currentStack().top, left, right, bottom, top, near, far, scratch);
        state.matrixChanged();
    }

    public static void glFrustum(double left, double right, double bottom, double top, double near, double far) {
        if (Geometry.compiling != null && Geometry.record(() -> frustum(left, right, bottom, top, near, far))) {
            return;
        }
        frustum(left, right, bottom, top, near, far);
    }

    private static void frustum(double left, double right, double bottom, double top, double near, double far) {
        Mat4.frustum(state.currentStack().top, left, right, bottom, top, near, far, scratch);
        state.matrixChanged();
    }

    public static void glMultMatrixf(FloatBuffer m) {
        float[] copy = new float[16];
        m.get(m.position(), copy);
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.MULTIPLY, copy))) {
            return;
        }
        multMatrix(copy);
    }

    public static void glMultMatrix(FloatBuffer m) {
        glMultMatrixf(m);
    }

    public static void glMultMatrixd(DoubleBuffer m) {
        float[] copy = new float[16];
        for (int i = 0; i < 16; i++) {
            copy[i] = (float) m.get(m.position() + i);
        }
        multMatrix(copy);
    }

    static void multMatrix(float[] m) {
        float[] top = state.currentStack().top;
        Mat4.multiply(top, m, top);
        state.matrixChanged();
    }

    public static void glLoadMatrixf(FloatBuffer m) {
        float[] copy = new float[16];
        m.get(m.position(), copy);
        if (Geometry.compiling != null && Geometry.record(new MatrixCommand(MatrixCommand.LOAD, copy))) {
            return;
        }
        loadMatrix(copy);
    }

    public static void glLoadMatrix(FloatBuffer m) {
        glLoadMatrixf(m);
    }

    static void loadMatrix(float[] m) {
        System.arraycopy(m, 0, state.currentStack().top, 0, 16);
        state.matrixChanged();
    }

    // GLU's matrix helpers and mipmap builder (LWJGL's call GL11 themselves, which would bypass the redirect).

    public static void gluPerspective(float fovy, float aspect, float near, float far) {
        double f = 1.0 / Math.tan(Math.toRadians(fovy) / 2.0);
        // A display list keeps the matrix in its command; multMatrix only reads it.
        float[] m = Geometry.compiling != null ? new float[16] : perspective;
        java.util.Arrays.fill(m, 0f);
        m[0] = (float) (f / aspect);
        m[5] = (float) f;
        m[10] = (far + near) / (near - far);
        m[11] = -1f;
        m[14] = 2f * far * near / (near - far);
        if (Geometry.compiling != null && Geometry.record(() -> multMatrix(m))) {
            return;
        }
        multMatrix(m);
    }

    /** GLU's mipmap builder, which in LWJGL calls OpenGL itself too (Thaumcraft's and Waila's textures). */
    public static int gluBuild2DMipmaps(int target, int components, int width, int height, int format, int type,
                                        ByteBuffer data) {
        return Textures.build2DMipmaps(target, components, width, height, format, type, address(data));
    }

    public static void gluOrtho2D(float left, float right, float bottom, float top) {
        glOrtho(left, right, bottom, top, -1, 1);
    }

    public static void gluLookAt(float eyeX, float eyeY, float eyeZ, float centerX, float centerY, float centerZ,
                                 float upX, float upY, float upZ) {
        float fx = centerX - eyeX;
        float fy = centerY - eyeY;
        float fz = centerZ - eyeZ;
        float fl = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        fx /= fl;
        fy /= fl;
        fz /= fl;
        float sx = fy * upZ - fz * upY;
        float sy = fz * upX - fx * upZ;
        float sz = fx * upY - fy * upX;
        float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        sx /= sl;
        sy /= sl;
        sz /= sl;
        float ux = sy * fz - sz * fy;
        float uy = sz * fx - sx * fz;
        float uz = sx * fy - sy * fx;
        float[] m = {sx, ux, -fx, 0, sy, uy, -fy, 0, sz, uz, -fz, 0, 0, 0, 0, 1};
        multMatrix(m);
        translate(-eyeX, -eyeY, -eyeZ);
    }

    // ================================================================================================ current attributes

    public static void glColor4f(float r, float g, float b, float a) {
        if (Geometry.compiling != null && Geometry.immediateMode < 0 && Geometry.record(() -> color(r, g, b, a))) {
            return;
        }
        color(r, g, b, a);
    }

    private static void color(float r, float g, float b, float a) {
        float[] c = state.color;
        c[0] = r;
        c[1] = g;
        c[2] = b;
        c[3] = a;
        if (Geometry.immediateMode >= 0) {
            Geometry.immediateAttributes |= 1;
        }
    }

    public static void glColor3f(float r, float g, float b) {
        glColor4f(r, g, b, 1f);
    }

    public static void glColor4d(double r, double g, double b, double a) {
        glColor4f((float) r, (float) g, (float) b, (float) a);
    }

    public static void glColor3d(double r, double g, double b) {
        glColor4f((float) r, (float) g, (float) b, 1f);
    }

    public static void glColor4ub(byte r, byte g, byte b, byte a) {
        glColor4f((r & 0xFF) / 255f, (g & 0xFF) / 255f, (b & 0xFF) / 255f, (a & 0xFF) / 255f);
    }

    public static void glColor3ub(byte r, byte g, byte b) {
        glColor4f((r & 0xFF) / 255f, (g & 0xFF) / 255f, (b & 0xFF) / 255f, 1f);
    }

    public static void glColor4b(byte r, byte g, byte b, byte a) {
        glColor4f(r / 127f, g / 127f, b / 127f, a / 127f);
    }

    public static void glNormal3f(float x, float y, float z) {
        if (Geometry.compiling != null && Geometry.immediateMode < 0 && Geometry.record(() -> normal(x, y, z))) {
            return;
        }
        normal(x, y, z);
    }

    public static void glNormal3d(double x, double y, double z) {
        glNormal3f((float) x, (float) y, (float) z);
    }

    public static void glNormal3b(byte x, byte y, byte z) {
        glNormal3f(x / 127f, y / 127f, z / 127f);
    }

    private static void normal(float x, float y, float z) {
        float[] n = state.normal;
        n[0] = x;
        n[1] = y;
        n[2] = z;
        if (Geometry.immediateMode >= 0) {
            Geometry.immediateAttributes |= 8;
        } else {
            state.uniformDirty = true;
        }
    }

    public static void glTexCoord2f(float s, float t) {
        multiTexCoord(GL_TEXTURE0, s, t);
    }

    public static void glTexCoord2d(double s, double t) {
        multiTexCoord(GL_TEXTURE0, (float) s, (float) t);
    }

    public static void glMultiTexCoord2f(int target, float s, float t) {
        multiTexCoord(target, s, t);
    }

    public static void glMultiTexCoord2fARB(int target, float s, float t) {
        multiTexCoord(target, s, t);
    }

    public static void glMultiTexCoord2d(int target, double s, double t) {
        multiTexCoord(target, (float) s, (float) t);
    }

    private static void multiTexCoord(int target, float s, float t) {
        int unit = (target - GL_TEXTURE0) & 3;
        if (Geometry.compiling != null && Geometry.immediateMode < 0 && Geometry.record(() -> texCoord(unit, s, t))) {
            return;
        }
        texCoord(unit, s, t);
    }

    private static void texCoord(int unit, float s, float t) {
        float[] c = state.texCoord[unit];
        c[0] = s;
        c[1] = t;
        c[2] = 0f;
        c[3] = 1f;
        if (Geometry.immediateMode >= 0) {
            Geometry.immediateAttributes |= 2 << Math.min(unit, 1);
        } else if (unit == 0) {
            state.uniformDirty = true;
        }
    }

    // ================================================================================================ immediate mode

    public static void glBegin(int mode) {
        Geometry.begin(mode);
    }

    /**
     * Whether a letter of the game's text can go to the renderer as one quad ({@code patch.Glyphs}): with the
     * renderer, outside glBegin/glEnd and with no display list being compiled.
     */
    public static boolean glyphs() {
        return renderer != null && Geometry.compiling == null && Geometry.immediateMode < 0;
    }

    /**
     * A letter: a triangle strip of {@code count} vertices (x, y, z, s, t each in {@code strip}), texture coordinates
     * for unit 0 and the current color, as the game draws it between glBegin and glEnd. Four vertices are one quad
     * written straight into the renderer's stream ({@link Geometry#glyph}); any other count goes the usual way.
     */
    public static void glyph(float[] strip, int count) {
        if (count == 4 && glyphs()) {
            Geometry.glyph(strip);
            return;
        }
        Geometry.begin(GL_TRIANGLE_STRIP);
        for (int i = 0; i < Math.min(count, 4); i++) {
            texCoord(0, strip[i * 5 + 3], strip[i * 5 + 4]);
            Geometry.vertex(strip[i * 5], strip[i * 5 + 1], strip[i * 5 + 2]);
        }
        Geometry.end();
    }

    public static void glEnd() {
        Geometry.end();
    }

    public static void glVertex3f(float x, float y, float z) {
        Geometry.vertex(x, y, z);
    }

    public static void glVertex2f(float x, float y) {
        Geometry.vertex(x, y, 0f);
    }

    public static void glVertex3d(double x, double y, double z) {
        Geometry.vertex((float) x, (float) y, (float) z);
    }

    public static void glVertex2d(double x, double y) {
        Geometry.vertex((float) x, (float) y, 0f);
    }

    public static void glVertex2i(int x, int y) {
        Geometry.vertex(x, y, 0f);
    }

    public static void glVertex3i(int x, int y, int z) {
        Geometry.vertex(x, y, z);
    }

    public static void glRectf(float x1, float y1, float x2, float y2) {
        Geometry.begin(GL_QUADS);
        Geometry.vertex(x1, y1, 0f);
        Geometry.vertex(x2, y1, 0f);
        Geometry.vertex(x2, y2, 0f);
        Geometry.vertex(x1, y2, 0f);
        Geometry.end();
    }

    public static void glRecti(int x1, int y1, int x2, int y2) {
        glRectf(x1, y1, x2, y2);
    }

    // ================================================================================================ client arrays

    public static void glEnableClientState(int array) {
        clientState(array, true);
    }

    public static void glDisableClientState(int array) {
        clientState(array, false);
    }

    private static void clientState(int array, boolean on) {
        switch (array) {
            case GL_VERTEX_ARRAY -> Geometry.vertex.enabled = on;
            case GL_COLOR_ARRAY -> Geometry.color.enabled = on;
            case GL_NORMAL_ARRAY -> Geometry.normal.enabled = on;
            case GL_TEXTURE_COORD_ARRAY -> Geometry.texCoordArray().enabled = on;
            default -> {
            }
        }
    }

    public static void glClientActiveTexture(int texture) {
        Geometry.clientActiveTexture = (texture - GL_TEXTURE0) & 3;
    }

    public static void glClientActiveTextureARB(int texture) {
        glClientActiveTexture(texture);
    }

    // LWJGL 3: (size, type, stride, pointer)
    public static void glVertexPointer(int size, int type, int stride, ByteBuffer pointer) {
        Geometry.vertex.set(size, type, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int type, int stride, FloatBuffer pointer) {
        Geometry.vertex.set(size, type, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int type, int stride, ShortBuffer pointer) {
        Geometry.vertex.set(size, type, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int type, int stride, IntBuffer pointer) {
        Geometry.vertex.set(size, type, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int type, int stride, long pointer) {
        Geometry.vertex.setOffset(size, type, stride, pointer);
    }

    // LWJGL 2 (Lich's mirrors): (size, stride, typed buffer)
    public static void glVertexPointer(int size, int stride, FloatBuffer pointer) {
        Geometry.vertex.set(size, GL_FLOAT, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int stride, DoubleBuffer pointer) {
        Geometry.vertex.set(size, GL_DOUBLE, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int stride, IntBuffer pointer) {
        Geometry.vertex.set(size, GL_INT, stride, address(pointer));
    }

    public static void glVertexPointer(int size, int stride, ShortBuffer pointer) {
        Geometry.vertex.set(size, GL_SHORT, stride, address(pointer));
    }

    public static void glColorPointer(int size, int type, int stride, ByteBuffer pointer) {
        Geometry.color.set(size, type, stride, address(pointer));
    }

    public static void glColorPointer(int size, int type, int stride, FloatBuffer pointer) {
        Geometry.color.set(size, type, stride, address(pointer));
    }

    public static void glColorPointer(int size, int type, int stride, long pointer) {
        Geometry.color.setOffset(size, type, stride, pointer);
    }

    public static void glColorPointer(int size, boolean unsigned, int stride, ByteBuffer pointer) {
        Geometry.color.set(size, unsigned ? GL_UNSIGNED_BYTE : GL_BYTE, stride, address(pointer));
    }

    public static void glColorPointer(int size, int stride, FloatBuffer pointer) {
        Geometry.color.set(size, GL_FLOAT, stride, address(pointer));
    }

    public static void glColorPointer(int size, int stride, DoubleBuffer pointer) {
        Geometry.color.set(size, GL_DOUBLE, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int type, int stride, ByteBuffer pointer) {
        Geometry.texCoordArray().set(size, type, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int type, int stride, FloatBuffer pointer) {
        Geometry.texCoordArray().set(size, type, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int type, int stride, ShortBuffer pointer) {
        Geometry.texCoordArray().set(size, type, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int type, int stride, IntBuffer pointer) {
        Geometry.texCoordArray().set(size, type, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int type, int stride, long pointer) {
        Geometry.texCoordArray().setOffset(size, type, stride, pointer);
    }

    public static void glTexCoordPointer(int size, int stride, FloatBuffer pointer) {
        Geometry.texCoordArray().set(size, GL_FLOAT, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int stride, DoubleBuffer pointer) {
        Geometry.texCoordArray().set(size, GL_DOUBLE, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int stride, IntBuffer pointer) {
        Geometry.texCoordArray().set(size, GL_INT, stride, address(pointer));
    }

    public static void glTexCoordPointer(int size, int stride, ShortBuffer pointer) {
        Geometry.texCoordArray().set(size, GL_SHORT, stride, address(pointer));
    }

    public static void glNormalPointer(int type, int stride, ByteBuffer pointer) {
        Geometry.normal.set(3, type, stride, address(pointer));
    }

    public static void glNormalPointer(int type, int stride, FloatBuffer pointer) {
        Geometry.normal.set(3, type, stride, address(pointer));
    }

    public static void glNormalPointer(int type, int stride, long pointer) {
        Geometry.normal.setOffset(3, type, stride, pointer);
    }

    public static void glNormalPointer(int stride, ByteBuffer pointer) {
        Geometry.normal.set(3, GL_BYTE, stride, address(pointer));
    }

    public static void glNormalPointer(int stride, FloatBuffer pointer) {
        Geometry.normal.set(3, GL_FLOAT, stride, address(pointer));
    }

    public static void glNormalPointer(int stride, IntBuffer pointer) {
        Geometry.normal.set(3, GL_INT, stride, address(pointer));
    }

    public static void glDrawArrays(int mode, int first, int count) {
        Geometry.drawArrays(mode, first, count);
    }

    public static void glDrawElements(int mode, int count, int type, long indices) {
        Geometry.drawElements(mode, count, type, indices, true);
    }

    public static void glDrawElements(int mode, int count, int type, ByteBuffer indices) {
        Geometry.drawElements(mode, count, type, address(indices), false);
    }

    public static void glDrawElements(int mode, int type, ByteBuffer indices) {
        int size = Geometry.typeSize(type);
        Geometry.drawElements(mode, indices.remaining() / size, type, address(indices), false);
    }

    public static void glDrawElements(int mode, ByteBuffer indices) {
        Geometry.drawElements(mode, indices.remaining(), GL_UNSIGNED_BYTE, address(indices), false);
    }

    public static void glDrawElements(int mode, ShortBuffer indices) {
        Geometry.drawElements(mode, indices.remaining(), GL_UNSIGNED_SHORT, address(indices), false);
    }

    public static void glDrawElements(int mode, IntBuffer indices) {
        Geometry.drawElements(mode, indices.remaining(), GL_UNSIGNED_INT, address(indices), false);
    }

    // ================================================================================================ buffer objects

    public static int glGenBuffers() {
        return Geometry.genBuffer();
    }

    public static void glGenBuffers(IntBuffer buffers) {
        for (int i = buffers.position(); i < buffers.limit(); i++) {
            buffers.put(i, Geometry.genBuffer());
        }
    }

    public static void glBindBuffer(int target, int buffer) {
        Geometry.bindBuffer(target, buffer);
    }

    public static void glBufferData(int target, ByteBuffer data, int usage) {
        Geometry.GLBuffer buffer = Geometry.bound(target);
        if (buffer != null) {
            buffer.data(address(data), data == null ? 0 : data.remaining());
        }
    }

    public static void glBufferData(int target, FloatBuffer data, int usage) {
        Geometry.GLBuffer buffer = Geometry.bound(target);
        if (buffer != null) {
            buffer.data(address(data), data.remaining() * 4L);
        }
    }

    public static void glBufferData(int target, IntBuffer data, int usage) {
        Geometry.GLBuffer buffer = Geometry.bound(target);
        if (buffer != null) {
            buffer.data(address(data), data.remaining() * 4L);
        }
    }

    public static void glBufferData(int target, long size, int usage) {
        Geometry.GLBuffer buffer = Geometry.bound(target);
        if (buffer != null) {
            buffer.data(0, size);
        }
    }

    public static void glBufferSubData(int target, long offset, ByteBuffer data) {
        Geometry.GLBuffer buffer = Geometry.bound(target);
        if (buffer != null && buffer.address != 0 && offset >= 0 && offset + data.remaining() <= buffer.size) {
            org.lwjgl.system.MemoryUtil.memCopy(address(data), buffer.address + offset, data.remaining());
        }
    }

    public static void glDeleteBuffers(int buffer) {
        Geometry.deleteBuffer(buffer);
    }

    public static void glDeleteBuffers(IntBuffer buffers) {
        for (int i = buffers.position(); i < buffers.limit(); i++) {
            Geometry.deleteBuffer(buffers.get(i));
        }
    }

    public static boolean glIsBuffer(int buffer) {
        return Geometry.buffers.containsKey(buffer);
    }

    public static int glGenBuffersARB() {
        return glGenBuffers();
    }

    public static void glGenBuffersARB(IntBuffer buffers) {
        glGenBuffers(buffers);
    }

    public static void glBindBufferARB(int target, int buffer) {
        glBindBuffer(target, buffer);
    }

    public static void glBufferDataARB(int target, ByteBuffer data, int usage) {
        glBufferData(target, data, usage);
    }

    public static void glBufferDataARB(int target, long size, int usage) {
        glBufferData(target, size, usage);
    }

    public static void glBufferSubDataARB(int target, long offset, ByteBuffer data) {
        glBufferSubData(target, offset, data);
    }

    public static void glDeleteBuffersARB(int buffer) {
        glDeleteBuffers(buffer);
    }

    public static void glDeleteBuffersARB(IntBuffer buffers) {
        glDeleteBuffers(buffers);
    }

    // ================================================================================================ display lists

    public static int glGenLists(int range) {
        return Geometry.genLists(range);
    }

    public static void glNewList(int list, int mode) {
        Geometry.newList(list, mode);
    }

    public static void glEndList() {
        Geometry.endList();
    }

    public static void glCallList(int list) {
        Geometry.callList(list);
    }

    public static void glCallLists(IntBuffer lists) {
        for (int i = lists.position(); i < lists.limit(); i++) {
            Geometry.callList(listBase + lists.get(i));
        }
    }

    public static void glCallLists(int type, ByteBuffer lists) {
        int size = Geometry.typeSize(type);
        for (int i = lists.position(); i + size <= lists.limit(); i += size) {
            int id = switch (type) {
                case GL_UNSIGNED_BYTE -> lists.get(i) & 0xFF;
                case GL_BYTE -> lists.get(i);
                case GL_UNSIGNED_SHORT -> lists.getShort(i) & 0xFFFF;
                case GL_SHORT -> lists.getShort(i);
                default -> lists.getInt(i);
            };
            Geometry.callList(listBase + id);
        }
    }

    public static void glListBase(int base) {
        listBase = base;
    }

    public static void glDeleteLists(int list, int range) {
        Geometry.deleteLists(list, range);
    }

    public static boolean glIsList(int list) {
        return Geometry.isList(list);
    }

    // ================================================================================================ attribute stack

    /** In a traced frame (-Dichor.debug.traceFrame), logs a state change with where the game made it. */
    private static void traceCall(String what) {
        if (renderer != null && renderer.tracing()) {
            StackTraceElement[] stack = new Throwable().getStackTrace();
            StringBuilder where = new StringBuilder();
            for (int i = 2; i < Math.min(stack.length, 9); i++) {
                where.append(" < ").append(stack[i].getClassName()).append('.').append(stack[i].getMethodName());
            }
            org.apache.logging.log4j.LogManager.getLogger("Ichor").info("trace call {} (attribute stack {}){}", what, attributeStack.size(), where);
        }
    }

    public static void glPushAttrib(int mask) {
        traceCall("glPushAttrib 0x" + Integer.toHexString(mask));
        if (Geometry.compiling != null && Geometry.record(() -> attributeStack.push(state.save(mask)))) {
            return;
        }
        attributeStack.push(state.save(mask));
    }

    public static void glPopAttrib() {
        if (Geometry.compiling != null && Geometry.record(GL::popAttrib)) {
            return;
        }
        popAttrib();
    }

    private static void popAttrib() {
        traceCall("glPopAttrib");
        State.Saved saved = attributeStack.poll();
        if (saved != null) {
            state.restore(saved);
        }
    }

    public static void glPushClientAttrib(int mask) {
    }

    public static void glPopClientAttrib() {
    }

    // ================================================================================================ fog

    public static void glFogi(int name, int value) {
        glFogf(name, value);
    }

    public static void glFogf(int name, float value) {
        if (Geometry.compiling != null && Geometry.record(() -> fog(name, value))) {
            return;
        }
        fog(name, value);
    }

    private static void fog(int name, float value) {
        State s = state;
        switch (name) {
            case GL_FOG_MODE -> s.fogMode = (int) value;
            case GL_FOG_DENSITY -> s.fogDensity = value;
            case GL_FOG_START -> s.fogStart = value;
            case GL_FOG_END -> s.fogEnd = value;
            case GL_FOG_DISTANCE_MODE_NV -> s.fogDistanceMode = (int) value;
            default -> {
                return;
            }
        }
        s.uniformDirty = true;
    }

    public static void glFogfv(int name, FloatBuffer params) {
        if (name != GL_FOG_COLOR) {
            glFogf(name, params.get(params.position()));
            return;
        }
        float[] color = vec4(params);
        if (Geometry.compiling != null && Geometry.record(() -> fogColor(color))) {
            return;
        }
        fogColor(color);
    }

    public static void glFog(int name, FloatBuffer params) {
        glFogfv(name, params);
    }

    private static void fogColor(float[] color) {
        System.arraycopy(color, 0, state.fogColor, 0, 4);
        state.uniformDirty = true;
    }

    // ================================================================================================ lighting

    public static void glLightfv(int light, int name, FloatBuffer params) {
        float[] v = vec4(params);
        if (Geometry.compiling != null && Geometry.record(() -> light(light, name, v))) {
            return;
        }
        light(light, name, v);
    }

    public static void glLight(int light, int name, FloatBuffer params) {
        glLightfv(light, name, params);
    }

    public static void glLightf(int light, int name, float param) {
    }

    public static void glLighti(int light, int name, int param) {
    }

    private static void light(int light, int name, float[] v) {
        int i = light - GL_LIGHT0;
        if (i < 0 || i >= State.LIGHTS) {
            return;
        }
        State s = state;
        switch (name) {
            case GL_POSITION -> Mat4.transform(s.modelview.top, v[0], v[1], v[2], v[3], s.lightPosition[i]);
            case GL_DIFFUSE -> System.arraycopy(v, 0, s.lightDiffuse[i], 0, 4);
            case GL_AMBIENT -> System.arraycopy(v, 0, s.lightAmbient[i], 0, 4);
            default -> {
                return;
            }
        }
        s.uniformDirty = true;
    }

    public static void glLightModelfv(int name, FloatBuffer params) {
        if (name != GL_LIGHT_MODEL_AMBIENT) {
            return;
        }
        float[] v = vec4(params);
        if (Geometry.compiling != null && Geometry.record(() -> lightModel(v))) {
            return;
        }
        lightModel(v);
    }

    public static void glLightModel(int name, FloatBuffer params) {
        glLightModelfv(name, params);
    }

    public static void glLightModeli(int name, int param) {
    }

    public static void glLightModelf(int name, float param) {
    }

    private static void lightModel(float[] v) {
        System.arraycopy(v, 0, state.lightModelAmbient, 0, 4);
        state.uniformDirty = true;
    }

    public static void glMaterialfv(int face, int name, FloatBuffer params) {
        float[] v = vec4(params);
        if (Geometry.compiling != null && Geometry.record(() -> material(name, v))) {
            return;
        }
        material(name, v);
    }

    public static void glMaterial(int face, int name, FloatBuffer params) {
        glMaterialfv(face, name, params);
    }

    public static void glMaterialf(int face, int name, float param) {
    }

    private static void material(int name, float[] v) {
        State s = state;
        switch (name) {
            case GL_AMBIENT -> System.arraycopy(v, 0, s.materialAmbient, 0, 4);
            case GL_DIFFUSE -> System.arraycopy(v, 0, s.materialDiffuse, 0, 4);
            case GL_AMBIENT_AND_DIFFUSE -> {
                System.arraycopy(v, 0, s.materialAmbient, 0, 4);
                System.arraycopy(v, 0, s.materialDiffuse, 0, 4);
            }
            case GL_EMISSION -> System.arraycopy(v, 0, s.materialEmission, 0, 4);
            default -> {
                return;
            }
        }
        s.uniformDirty = true;
    }

    public static void glColorMaterial(int face, int mode) {
        state.colorMaterialMode = mode;
        state.uniformDirty = true;
    }

    // ================================================================================================ texture environment

    public static void glActiveTexture(int texture) {
        if (Geometry.compiling != null && Geometry.record(() -> state.activeTexture = (texture - GL_TEXTURE0) & 3)) {
            return;
        }
        state.activeTexture = (texture - GL_TEXTURE0) & 3;
    }

    public static void glActiveTextureARB(int texture) {
        glActiveTexture(texture);
    }

    public static void glTexEnvi(int target, int name, int param) {
        if (Geometry.compiling != null && Geometry.record(() -> texEnv(target, name, param))) {
            return;
        }
        texEnv(target, name, param);
    }

    public static void glTexEnvf(int target, int name, float param) {
        if (name == GL_RGB_SCALE || name == GL_ALPHA_SCALE) {
            if (Geometry.compiling != null && Geometry.record(() -> texEnvScale(name, param))) {
                return;
            }
            texEnvScale(name, param);
            return;
        }
        glTexEnvi(target, name, (int) param);
    }

    private static void texEnvScale(int name, float value) {
        State s = state;
        if (name == GL_RGB_SCALE) {
            s.rgbScale[s.activeTexture] = value;
        } else {
            s.alphaScale[s.activeTexture] = value;
        }
        s.uniformDirty = true;
    }

    private static void texEnv(int target, int name, int param) {
        if (target != GL_TEXTURE_ENV) {
            return;
        }
        State s = state;
        int unit = s.activeTexture;
        switch (name) {
            case GL_TEXTURE_ENV_MODE -> s.envMode[unit] = param;
            case GL_COMBINE_RGB -> s.combineRgb[unit] = param;
            case GL_COMBINE_ALPHA -> s.combineAlpha[unit] = param;
            case GL_SOURCE0_RGB, GL_SOURCE1_RGB, GL_SOURCE2_RGB -> s.sourceRgb[unit][name - GL_SOURCE0_RGB] = param;
            case GL_SOURCE0_ALPHA, GL_SOURCE1_ALPHA, GL_SOURCE2_ALPHA -> s.sourceAlpha[unit][name - GL_SOURCE0_ALPHA] = param;
            case GL_OPERAND0_RGB, GL_OPERAND1_RGB, GL_OPERAND2_RGB -> s.operandRgb[unit][name - GL_OPERAND0_RGB] = param;
            case GL_OPERAND0_ALPHA, GL_OPERAND1_ALPHA, GL_OPERAND2_ALPHA -> s.operandAlpha[unit][name - GL_OPERAND0_ALPHA] = param;
            case GL_RGB_SCALE -> s.rgbScale[unit] = param;
            case GL_ALPHA_SCALE -> s.alphaScale[unit] = param;
            default -> {
                return;
            }
        }
        s.uniformDirty = true;
    }

    public static void glTexEnvfv(int target, int name, FloatBuffer params) {
        if (target != GL_TEXTURE_ENV || name != GL_TEXTURE_ENV_COLOR) {
            return;
        }
        float[] v = vec4(params);
        if (Geometry.compiling != null && Geometry.record(() -> envColor(v))) {
            return;
        }
        envColor(v);
    }

    public static void glTexEnv(int target, int name, FloatBuffer params) {
        glTexEnvfv(target, name, params);
    }

    private static void envColor(float[] v) {
        System.arraycopy(v, 0, state.envColor[state.activeTexture], 0, 4);
        state.uniformDirty = true;
    }

    public static void glTexGeni(int coord, int name, int param) {
        if (name != GL_TEXTURE_GEN_MODE) {
            return;
        }
        if (Geometry.compiling != null && Geometry.record(() -> texGenMode(coord, param))) {
            return;
        }
        texGenMode(coord, param);
    }

    private static void texGenMode(int coord, int mode) {
        int c = coord - GL_S;
        if (c < 0 || c > 3) {
            return;
        }
        state.texGenMode[state.activeTexture][c] = mode;
        state.uniformDirty = true;
    }

    public static void glTexGenfv(int coord, int name, FloatBuffer params) {
        float[] v = vec4(params);
        if (Geometry.compiling != null && Geometry.record(() -> texGenPlane(coord, name, v))) {
            return;
        }
        texGenPlane(coord, name, v);
    }

    public static void glTexGen(int coord, int name, FloatBuffer params) {
        glTexGenfv(coord, name, params);
    }

    private static void texGenPlane(int coord, int name, float[] v) {
        int c = coord - GL_S;
        if (c < 0 || c > 3) {
            return;
        }
        State s = state;
        int unit = s.activeTexture;
        if (name == GL_OBJECT_PLANE) {
            System.arraycopy(v, 0, s.objectPlane[unit][c], 0, 4);
        } else if (name == GL_EYE_PLANE) {
            if (!Mat4.planeTimesInverse(s.modelview.top, v[0], v[1], v[2], v[3], s.eyePlane[unit][c], scratch)) {
                System.arraycopy(v, 0, s.eyePlane[unit][c], 0, 4);
            }
        } else {
            return;
        }
        s.uniformDirty = true;
    }

    // ================================================================================================ textures

    public static int glGenTextures() {
        return Textures.gen();
    }

    public static void glGenTextures(IntBuffer textures) {
        for (int i = textures.position(); i < textures.limit(); i++) {
            textures.put(i, Textures.gen());
        }
    }

    public static void glDeleteTextures(int texture) {
        if (texture > 0) {
            Textures.delete(texture);
        }
    }

    public static void glDeleteTextures(IntBuffer textures) {
        for (int i = textures.position(); i < textures.limit(); i++) {
            glDeleteTextures(textures.get(i));
        }
    }

    public static boolean glIsTexture(int texture) {
        return Textures.exists(texture);
    }

    /** The renderer's own: the texture of a number, or null. */
    public static GLTexture texture(int id) {
        return Textures.exists(id) ? Textures.get(id) : null;
    }

    public static void glBindTexture(int target, int texture) {
        if (Geometry.compiling != null && Geometry.recordBind(target, texture)) {
            return;
        }
        Textures.bind(target, texture);
    }

    public static void glTexParameteri(int target, int name, int param) {
        Textures.parameter(target, name, param);
    }

    public static void glTexParameterf(int target, int name, float param) {
        Textures.parameter(target, name, param);
    }

    public static void glTexParameterfv(int target, int name, FloatBuffer params) {
        Textures.parameter(target, name, params.get(params.position()));
    }

    public static void glTexParameteriv(int target, int name, IntBuffer params) {
        Textures.parameter(target, name, params.get(params.position()));
    }

    public static int glGetTexParameteri(int target, int name) {
        return (int) Textures.getParameter(target, name);
    }

    public static float glGetTexParameterf(int target, int name) {
        return Textures.getParameter(target, name);
    }

    public static int glGetTexLevelParameteri(int target, int level, int name) {
        return Textures.getLevelParameter(target, level, name);
    }

    public static void glPixelStorei(int name, int param) {
        switch (name) {
            case GL_UNPACK_ROW_LENGTH -> Textures.unpackRowLength = param;
            case GL_UNPACK_SKIP_ROWS -> Textures.unpackSkipRows = param;
            case GL_UNPACK_SKIP_PIXELS -> Textures.unpackSkipPixels = param;
            case GL_UNPACK_ALIGNMENT -> Textures.unpackAlignment = param;
            case GL_PACK_ROW_LENGTH -> Textures.packRowLength = param;
            case GL_PACK_SKIP_ROWS -> Textures.packSkipRows = param;
            case GL_PACK_SKIP_PIXELS -> Textures.packSkipPixels = param;
            case GL_PACK_ALIGNMENT -> Textures.packAlignment = param;
            default -> {
            }
        }
    }

    public static void glPixelStoref(int name, float param) {
        glPixelStorei(name, (int) param);
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border,
                                    int format, int type, ByteBuffer pixels) {
        Textures.texImage2D(target, level, internalFormat, width, height, format, type, address(pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border,
                                    int format, int type, IntBuffer pixels) {
        Textures.texImage2D(target, level, internalFormat, width, height, format, type, address(pixels));
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border,
                                    int format, int type, FloatBuffer pixels) {
        Textures.texImage2D(target, level, internalFormat, width, height, format, type, 0);
    }

    public static void glTexImage2D(int target, int level, int internalFormat, int width, int height, int border,
                                    int format, int type, long pixels) {
        Textures.texImage2D(target, level, internalFormat, width, height, format, type, pixels);
    }

    public static void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
                                       ByteBuffer pixels) {
        Textures.texSubImage2D(target, level, x, y, width, height, format, type, address(pixels));
    }

    public static void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
                                       IntBuffer pixels) {
        Textures.texSubImage2D(target, level, x, y, width, height, format, type, address(pixels));
    }

    public static void glTexSubImage2D(int target, int level, int x, int y, int width, int height, int format, int type,
                                       long pixels) {
        Textures.texSubImage2D(target, level, x, y, width, height, format, type, pixels);
    }

    public static void glCopyTexSubImage2D(int target, int level, int dx, int dy, int x, int y, int width, int height) {
        Textures.copyTexSubImage2D(target, level, dx, dy, x, y, width, height);
    }

    public static void glCopyTexImage2D(int target, int level, int internalFormat, int x, int y, int width, int height, int border) {
        Textures.copyTexImage2D(target, level, internalFormat, x, y, width, height);
    }

    public static void glGetTexImage(int target, int level, int format, int type, IntBuffer pixels) {
        Textures.getTexImage(target, level, format, type, address(pixels));
    }

    public static void glGetTexImage(int target, int level, int format, int type, ByteBuffer pixels) {
        Textures.getTexImage(target, level, format, type, address(pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, IntBuffer pixels) {
        Textures.readPixels(x, y, width, height, format, type, address(pixels));
    }

    public static void glReadPixels(int x, int y, int width, int height, int format, int type, ByteBuffer pixels) {
        Textures.readPixels(x, y, width, height, format, type, address(pixels));
    }

    public static void glReadBuffer(int mode) {
    }

    // ================================================================================================ framebuffer objects

    // EXT_framebuffer_object (Framebuffers). Not compiled into display lists: OpenGL runs these at once.

    public static int glGenFramebuffersEXT() {
        return Framebuffers.genFramebuffer();
    }

    public static void glGenFramebuffersEXT(IntBuffer framebuffers) {
        for (int i = framebuffers.position(); i < framebuffers.limit(); i++) {
            framebuffers.put(i, Framebuffers.genFramebuffer());
        }
    }

    public static void glDeleteFramebuffersEXT(int framebuffer) {
        Framebuffers.deleteFramebuffer(framebuffer);
    }

    public static void glDeleteFramebuffersEXT(IntBuffer framebuffers) {
        for (int i = framebuffers.position(); i < framebuffers.limit(); i++) {
            Framebuffers.deleteFramebuffer(framebuffers.get(i));
        }
    }

    public static boolean glIsFramebufferEXT(int framebuffer) {
        return Framebuffers.isFramebuffer(framebuffer);
    }

    public static void glBindFramebufferEXT(int target, int framebuffer) {
        Framebuffers.bindFramebuffer(target, framebuffer);
    }

    public static void glFramebufferTexture2DEXT(int target, int attachment, int textureTarget, int texture, int level) {
        Framebuffers.framebufferTexture2D(target, attachment, textureTarget, texture, level);
    }

    public static void glFramebufferRenderbufferEXT(int target, int attachment, int renderbufferTarget, int renderbuffer) {
        Framebuffers.framebufferRenderbuffer(target, attachment, renderbufferTarget, renderbuffer);
    }

    public static int glCheckFramebufferStatusEXT(int target) {
        return Framebuffers.checkFramebufferStatus(target);
    }

    public static int glGenRenderbuffersEXT() {
        return Framebuffers.genRenderbuffer();
    }

    public static void glGenRenderbuffersEXT(IntBuffer renderbuffers) {
        for (int i = renderbuffers.position(); i < renderbuffers.limit(); i++) {
            renderbuffers.put(i, Framebuffers.genRenderbuffer());
        }
    }

    public static void glDeleteRenderbuffersEXT(int renderbuffer) {
        Framebuffers.deleteRenderbuffer(renderbuffer);
    }

    public static void glDeleteRenderbuffersEXT(IntBuffer renderbuffers) {
        for (int i = renderbuffers.position(); i < renderbuffers.limit(); i++) {
            Framebuffers.deleteRenderbuffer(renderbuffers.get(i));
        }
    }

    public static boolean glIsRenderbufferEXT(int renderbuffer) {
        return Framebuffers.isRenderbuffer(renderbuffer);
    }

    public static void glBindRenderbufferEXT(int target, int renderbuffer) {
        Framebuffers.bindRenderbuffer(target, renderbuffer);
    }

    public static void glRenderbufferStorageEXT(int target, int internalFormat, int width, int height) {
        Framebuffers.renderbufferStorage(target, internalFormat, width, height);
    }

    public static void glDrawBuffer(int mode) {
    }

    // ================================================================================================ GLSL programs (Programs)

    private static final float[] uniformFloats = new float[4];
    private static final int[] uniformInts = new int[4];

    public static int glCreateProgramObjectARB() {
        return Programs.createProgram();
    }

    public static int glCreateProgram() {
        return Programs.createProgram();
    }

    public static int glCreateShaderObjectARB(int type) {
        return Programs.createShader(type);
    }

    public static int glCreateShader(int type) {
        return Programs.createShader(type);
    }

    public static void glCompileShaderARB(int shader) {
        Programs.compileShader(shader);
    }

    public static void glCompileShader(int shader) {
        Programs.compileShader(shader);
    }

    public static void glAttachObjectARB(int program, int shader) {
        Programs.attach(program, shader);
    }

    public static void glAttachShader(int program, int shader) {
        Programs.attach(program, shader);
    }

    public static void glDetachObjectARB(int program, int shader) {
        Programs.detach(program, shader);
    }

    public static void glDetachShader(int program, int shader) {
        Programs.detach(program, shader);
    }

    public static void glLinkProgramARB(int program) {
        Programs.link(program);
    }

    public static void glLinkProgram(int program) {
        Programs.link(program);
    }

    public static void glValidateProgramARB(int program) {
        Programs.validate(program);
    }

    public static void glValidateProgram(int program) {
        Programs.validate(program);
    }

    public static void glShaderSourceARB(int shader, CharSequence string) {
        Programs.shaderSource(shader, string);
    }

    public static void glShaderSource(int shader, CharSequence string) {
        Programs.shaderSource(shader, string);
    }

    public static void glShaderSourceARB(int shader, CharSequence... strings) {
        Programs.shaderSource(shader, strings);
    }

    public static void glShaderSource(int shader, CharSequence... strings) {
        Programs.shaderSource(shader, strings);
    }

    public static void glShaderSourceARB(int shader, ByteBuffer string) {
        Programs.shaderSource(shader, string);
    }

    public static void glShaderSource(int shader, ByteBuffer string) {
        Programs.shaderSource(shader, string);
    }

    public static int glGetUniformLocationARB(int program, CharSequence name) {
        return Programs.getUniformLocation(program, name);
    }

    public static int glGetUniformLocation(int program, CharSequence name) {
        return Programs.getUniformLocation(program, name);
    }

    public static int glGetUniformLocationARB(int program, ByteBuffer name) {
        return Programs.getUniformLocation(program, name);
    }

    public static int glGetUniformLocation(int program, ByteBuffer name) {
        return Programs.getUniformLocation(program, name);
    }

    public static int glGetAttribLocationARB(int program, CharSequence name) {
        return Programs.getAttribLocation(program, name);
    }

    public static int glGetAttribLocation(int program, CharSequence name) {
        return Programs.getAttribLocation(program, name);
    }

    public static void glBindAttribLocationARB(int program, int index, CharSequence name) {
        Programs.bindAttribLocation(program, index, name);
    }

    public static void glBindAttribLocation(int program, int index, CharSequence name) {
        Programs.bindAttribLocation(program, index, name);
    }

    public static String glGetInfoLogARB(int object, int maxLength) {
        return Programs.infoLog(object, maxLength);
    }

    public static String glGetInfoLogARB(int object) {
        return Programs.infoLog(object, -1);
    }

    public static String glGetShaderInfoLog(int shader, int maxLength) {
        return Programs.infoLog(shader, maxLength);
    }

    public static String glGetShaderInfoLog(int shader) {
        return Programs.infoLog(shader, -1);
    }

    public static String glGetProgramInfoLog(int program, int maxLength) {
        return Programs.infoLog(program, maxLength);
    }

    public static String glGetProgramInfoLog(int program) {
        return Programs.infoLog(program, -1);
    }

    public static int glGetObjectParameteriARB(int object, int name) {
        return Programs.getParameter(object, name);
    }

    public static int glGetShaderi(int object, int name) {
        return Programs.getParameter(object, name);
    }

    public static int glGetProgrami(int program, int name) {
        return Programs.getParameter(program, name);
    }

    public static void glGetObjectParameterivARB(int object, int name, IntBuffer params) {
        params.put(params.position(), Programs.getParameter(object, name));
    }

    public static void glGetShaderiv(int object, int name, IntBuffer params) {
        params.put(params.position(), Programs.getParameter(object, name));
    }

    public static void glGetProgramiv(int program, int name, IntBuffer params) {
        params.put(params.position(), Programs.getParameter(program, name));
    }

    public static boolean glIsProgram(int program) {
        return Programs.isProgram(program);
    }

    public static boolean glIsShader(int shader) {
        return Programs.isShader(shader);
    }

    public static void glDeleteObjectARB(int object) {
        Programs.delete(object);
    }

    public static void glDeleteShader(int shader) {
        Programs.delete(shader);
    }

    public static void glDeleteProgram(int program) {
        Programs.delete(program);
    }

    public static int glGetHandleARB(int name) {
        return name == 0x8B40 ? Programs.current() : 0;
    }

    public static void glUseProgramObjectARB(int program) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.use(program))) {
            return;
        }
        Programs.use(program);
    }

    public static void glUseProgram(int program) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.use(program))) {
            return;
        }
        Programs.use(program);
    }

    public static void glUniform1fARB(int location, float x) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 1, new float[]{x}, 1))) {
            return;
        }
        uniformFloats[0] = x;
        Programs.uniformFloats(location, 1, uniformFloats, 1);
    }

    public static void glUniform1f(int location, float x) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 1, new float[]{x}, 1))) {
            return;
        }
        uniformFloats[0] = x;
        Programs.uniformFloats(location, 1, uniformFloats, 1);
    }

    public static void glUniform1fvARB(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 1, copy, copy.length / 1))) {
                return;
            }
        }
        Programs.uniformFloats(location, 1, values);
    }

    public static void glUniform1fv(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 1, copy, copy.length / 1))) {
                return;
            }
        }
        Programs.uniformFloats(location, 1, values);
    }

    public static void glUniform1iARB(int location, int x) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 1, new int[]{x}, 1))) {
            return;
        }
        uniformInts[0] = x;
        Programs.uniformInts(location, 1, uniformInts, 1);
    }

    public static void glUniform1i(int location, int x) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 1, new int[]{x}, 1))) {
            return;
        }
        uniformInts[0] = x;
        Programs.uniformInts(location, 1, uniformInts, 1);
    }

    public static void glUniform1ivARB(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 1, copy, copy.length / 1))) {
                return;
            }
        }
        Programs.uniformInts(location, 1, values);
    }

    public static void glUniform1iv(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 1, copy, copy.length / 1))) {
                return;
            }
        }
        Programs.uniformInts(location, 1, values);
    }

    public static void glUniform2fARB(int location, float x, float y) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 2, new float[]{x, y}, 1))) {
            return;
        }
        uniformFloats[0] = x; uniformFloats[1] = y;
        Programs.uniformFloats(location, 2, uniformFloats, 1);
    }

    public static void glUniform2f(int location, float x, float y) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 2, new float[]{x, y}, 1))) {
            return;
        }
        uniformFloats[0] = x; uniformFloats[1] = y;
        Programs.uniformFloats(location, 2, uniformFloats, 1);
    }

    public static void glUniform2fvARB(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 2, copy, copy.length / 2))) {
                return;
            }
        }
        Programs.uniformFloats(location, 2, values);
    }

    public static void glUniform2fv(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 2, copy, copy.length / 2))) {
                return;
            }
        }
        Programs.uniformFloats(location, 2, values);
    }

    public static void glUniform2iARB(int location, int x, int y) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 2, new int[]{x, y}, 1))) {
            return;
        }
        uniformInts[0] = x; uniformInts[1] = y;
        Programs.uniformInts(location, 2, uniformInts, 1);
    }

    public static void glUniform2i(int location, int x, int y) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 2, new int[]{x, y}, 1))) {
            return;
        }
        uniformInts[0] = x; uniformInts[1] = y;
        Programs.uniformInts(location, 2, uniformInts, 1);
    }

    public static void glUniform2ivARB(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 2, copy, copy.length / 2))) {
                return;
            }
        }
        Programs.uniformInts(location, 2, values);
    }

    public static void glUniform2iv(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 2, copy, copy.length / 2))) {
                return;
            }
        }
        Programs.uniformInts(location, 2, values);
    }

    public static void glUniform3fARB(int location, float x, float y, float z) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 3, new float[]{x, y, z}, 1))) {
            return;
        }
        uniformFloats[0] = x; uniformFloats[1] = y; uniformFloats[2] = z;
        Programs.uniformFloats(location, 3, uniformFloats, 1);
    }

    public static void glUniform3f(int location, float x, float y, float z) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 3, new float[]{x, y, z}, 1))) {
            return;
        }
        uniformFloats[0] = x; uniformFloats[1] = y; uniformFloats[2] = z;
        Programs.uniformFloats(location, 3, uniformFloats, 1);
    }

    public static void glUniform3fvARB(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 3, copy, copy.length / 3))) {
                return;
            }
        }
        Programs.uniformFloats(location, 3, values);
    }

    public static void glUniform3fv(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 3, copy, copy.length / 3))) {
                return;
            }
        }
        Programs.uniformFloats(location, 3, values);
    }

    public static void glUniform3iARB(int location, int x, int y, int z) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 3, new int[]{x, y, z}, 1))) {
            return;
        }
        uniformInts[0] = x; uniformInts[1] = y; uniformInts[2] = z;
        Programs.uniformInts(location, 3, uniformInts, 1);
    }

    public static void glUniform3i(int location, int x, int y, int z) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 3, new int[]{x, y, z}, 1))) {
            return;
        }
        uniformInts[0] = x; uniformInts[1] = y; uniformInts[2] = z;
        Programs.uniformInts(location, 3, uniformInts, 1);
    }

    public static void glUniform3ivARB(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 3, copy, copy.length / 3))) {
                return;
            }
        }
        Programs.uniformInts(location, 3, values);
    }

    public static void glUniform3iv(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 3, copy, copy.length / 3))) {
                return;
            }
        }
        Programs.uniformInts(location, 3, values);
    }

    public static void glUniform4fARB(int location, float x, float y, float z, float w) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 4, new float[]{x, y, z, w}, 1))) {
            return;
        }
        uniformFloats[0] = x; uniformFloats[1] = y; uniformFloats[2] = z; uniformFloats[3] = w;
        Programs.uniformFloats(location, 4, uniformFloats, 1);
    }

    public static void glUniform4f(int location, float x, float y, float z, float w) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformFloats(location, 4, new float[]{x, y, z, w}, 1))) {
            return;
        }
        uniformFloats[0] = x; uniformFloats[1] = y; uniformFloats[2] = z; uniformFloats[3] = w;
        Programs.uniformFloats(location, 4, uniformFloats, 1);
    }

    public static void glUniform4fvARB(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 4, copy, copy.length / 4))) {
                return;
            }
        }
        Programs.uniformFloats(location, 4, values);
    }

    public static void glUniform4fv(int location, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformFloats(location, 4, copy, copy.length / 4))) {
                return;
            }
        }
        Programs.uniformFloats(location, 4, values);
    }

    public static void glUniform4iARB(int location, int x, int y, int z, int w) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 4, new int[]{x, y, z, w}, 1))) {
            return;
        }
        uniformInts[0] = x; uniformInts[1] = y; uniformInts[2] = z; uniformInts[3] = w;
        Programs.uniformInts(location, 4, uniformInts, 1);
    }

    public static void glUniform4i(int location, int x, int y, int z, int w) {
        if (Geometry.compiling != null && Geometry.record(() -> Programs.uniformInts(location, 4, new int[]{x, y, z, w}, 1))) {
            return;
        }
        uniformInts[0] = x; uniformInts[1] = y; uniformInts[2] = z; uniformInts[3] = w;
        Programs.uniformInts(location, 4, uniformInts, 1);
    }

    public static void glUniform4ivARB(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 4, copy, copy.length / 4))) {
                return;
            }
        }
        Programs.uniformInts(location, 4, values);
    }

    public static void glUniform4iv(int location, IntBuffer values) {
        if (Geometry.compiling != null) {
            int[] copy = new int[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformInts(location, 4, copy, copy.length / 4))) {
                return;
            }
        }
        Programs.uniformInts(location, 4, values);
    }

    public static void glUniformMatrix2fvARB(int location, boolean transpose, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformMatrix(location, 2, transpose, copy, copy.length / 4))) {
                return;
            }
        }
        Programs.uniformMatrix(location, 2, transpose, values);
    }

    public static void glUniformMatrix2fv(int location, boolean transpose, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformMatrix(location, 2, transpose, copy, copy.length / 4))) {
                return;
            }
        }
        Programs.uniformMatrix(location, 2, transpose, values);
    }

    public static void glUniformMatrix3fvARB(int location, boolean transpose, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformMatrix(location, 3, transpose, copy, copy.length / 9))) {
                return;
            }
        }
        Programs.uniformMatrix(location, 3, transpose, values);
    }

    public static void glUniformMatrix3fv(int location, boolean transpose, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformMatrix(location, 3, transpose, copy, copy.length / 9))) {
                return;
            }
        }
        Programs.uniformMatrix(location, 3, transpose, values);
    }

    public static void glUniformMatrix4fvARB(int location, boolean transpose, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformMatrix(location, 4, transpose, copy, copy.length / 16))) {
                return;
            }
        }
        Programs.uniformMatrix(location, 4, transpose, values);
    }

    public static void glUniformMatrix4fv(int location, boolean transpose, FloatBuffer values) {
        if (Geometry.compiling != null) {
            float[] copy = new float[values.remaining()];
            values.duplicate().get(copy);
            if (Geometry.record(() -> Programs.uniformMatrix(location, 4, transpose, copy, copy.length / 16))) {
                return;
            }
        }
        Programs.uniformMatrix(location, 4, transpose, values);
    }

    /** Generic attributes aren't supported (no program declaring one links), so their current values go nowhere. */
    public static void glVertexAttrib4fARB(int index, float x, float y, float z, float w) {
    }

    /** Generic attributes aren't supported (no program declaring one links), so their current values go nowhere. */
    public static void glVertexAttrib4f(int index, float x, float y, float z, float w) {
    }

    // ================================================================================================ queries

    public static int glGetInteger(int name) {
        int n = query(name, values);
        return n > 0 ? Math.round(values[0]) : 0;
    }

    public static void glGetIntegerv(int name, IntBuffer params) {
        int n = query(name, values);
        for (int i = 0; i < n && params.position() + i < params.limit(); i++) {
            params.put(params.position() + i, Math.round(values[i]));
        }
    }

    public static void glGetInteger(int name, IntBuffer params) {
        glGetIntegerv(name, params);
    }

    public static float glGetFloat(int name) {
        int n = query(name, values);
        return n > 0 ? values[0] : 0f;
    }

    public static void glGetFloatv(int name, FloatBuffer params) {
        int n = query(name, values);
        for (int i = 0; i < n && params.position() + i < params.limit(); i++) {
            params.put(params.position() + i, values[i]);
        }
    }

    public static void glGetFloat(int name, FloatBuffer params) {
        glGetFloatv(name, params);
    }

    public static boolean glGetBoolean(int name) {
        if (name == GL_DEPTH_WRITEMASK) {
            return state.depthMask;
        }
        int n = query(name, values);
        return n > 0 && values[0] != 0f;
    }

    /** Writes the value(s) of {@code name} to {@code out}; returns how many. */
    private static int query(int name, float[] out) {
        State s = state;
        switch (name) {
            case GL_MODELVIEW_MATRIX -> {
                System.arraycopy(s.modelview.top, 0, out, 0, 16);
                return 16;
            }
            case GL_PROJECTION_MATRIX -> {
                System.arraycopy(s.projection.top, 0, out, 0, 16);
                return 16;
            }
            case GL_TEXTURE_MATRIX -> {
                System.arraycopy(s.texture[s.activeTexture].top, 0, out, 0, 16);
                return 16;
            }
            case GL_VIEWPORT -> {
                return put(out, s.viewportX, s.viewportY, s.viewportWidth, s.viewportHeight);
            }
            case GL_SCISSOR_BOX -> {
                return put(out, s.scissorX, s.scissorY, s.scissorWidth, s.scissorHeight);
            }
            case GL_CURRENT_COLOR -> {
                return put(out, s.color[0], s.color[1], s.color[2], s.color[3]);
            }
            case GL_CURRENT_NORMAL -> {
                return put(out, s.normal[0], s.normal[1], s.normal[2]);
            }
            case GL_CURRENT_TEXTURE_COORDS -> {
                float[] t = s.texCoord[s.activeTexture];
                return put(out, t[0], t[1], t[2], t[3]);
            }
            case GL_FOG_COLOR -> {
                return put(out, s.fogColor[0], s.fogColor[1], s.fogColor[2], s.fogColor[3]);
            }
            case GL_COLOR_CLEAR_VALUE -> {
                return put(out, s.clearColor[0], s.clearColor[1], s.clearColor[2], s.clearColor[3]);
            }
            case GL_COLOR_WRITEMASK -> {
                return put(out, s.maskRed ? 1 : 0, s.maskGreen ? 1 : 0, s.maskBlue ? 1 : 0, s.maskAlpha ? 1 : 0);
            }
            case GL_DEPTH_RANGE -> {
                return put(out, s.depthNear, s.depthFar);
            }
            case GL_MAX_VIEWPORT_DIMS -> {
                int max = renderer == null ? 16384 : renderer.gpu.maxTextureSize;
                return put(out, max, max);
            }
            case GL_LIGHT_MODEL_AMBIENT -> {
                return put(out, s.lightModelAmbient[0], s.lightModelAmbient[1], s.lightModelAmbient[2], s.lightModelAmbient[3]);
            }
            default -> {
                return put(out, single(name));
            }
        }
    }

    private static float single(int name) {
        State s = state;
        return switch (name) {
            case GL_MAX_TEXTURE_SIZE, GL_MAX_RENDERBUFFER_SIZE, GL_MAX_CUBE_MAP_TEXTURE_SIZE ->
                    renderer == null ? 16384 : renderer.gpu.maxTextureSize;
            case GL_MAX_3D_TEXTURE_SIZE -> 2048;
            case GL_TEXTURE_BINDING_2D -> s.boundTexture[s.activeTexture] == null ? 0 : s.boundTexture[s.activeTexture].id;
            case GL_MATRIX_MODE -> s.matrixMode;
            case GL_CURRENT_PROGRAM -> Programs.current();
            case GL_ACTIVE_TEXTURE -> GL_TEXTURE0 + s.activeTexture;
            case GL_CLIENT_ACTIVE_TEXTURE -> GL_TEXTURE0 + Geometry.clientActiveTexture;
            case GL_MAX_TEXTURE_UNITS, GL_MAX_TEXTURE_COORDS, GL_MAX_TEXTURE_IMAGE_UNITS -> State.UNITS;
            case GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS -> State.UNITS;
            case GL_MAX_LIGHTS -> 8;
            case GL_MAX_CLIP_PLANES -> 6;
            case GL_MAX_MODELVIEW_STACK_DEPTH -> 1024;
            case GL_MAX_PROJECTION_STACK_DEPTH, GL_MAX_TEXTURE_STACK_DEPTH -> 64;
            case GL_MODELVIEW_STACK_DEPTH -> s.modelview.depth();
            case GL_PROJECTION_STACK_DEPTH -> s.projection.depth();
            case GL_TEXTURE_STACK_DEPTH -> s.texture[s.activeTexture].depth();
            case GL_DEPTH_BITS -> 24;
            case GL_STENCIL_BITS -> renderer == null || renderer.gpu.depthHasStencil ? 8 : 0;
            case GL_RED_BITS, GL_GREEN_BITS, GL_BLUE_BITS, GL_ALPHA_BITS -> 8;
            case GL_MAX_TEXTURE_MAX_ANISOTROPY -> renderer == null ? 16f : renderer.gpu.maxAnisotropy;
            case GL_MAX_TEXTURE_LOD_BIAS -> 15;
            case GL_BLEND_SRC, GL_BLEND_SRC_RGB -> s.blendSrcRgb;
            case GL_BLEND_DST, GL_BLEND_DST_RGB -> s.blendDstRgb;
            case GL_BLEND_SRC_ALPHA -> s.blendSrcAlpha;
            case GL_BLEND_DST_ALPHA -> s.blendDstAlpha;
            case GL_DEPTH_FUNC -> s.depthFunc;
            case GL_DEPTH_WRITEMASK -> s.depthMask ? 1 : 0;
            case GL_DEPTH_CLEAR_VALUE -> s.clearDepth;
            case GL_ALPHA_TEST_FUNC -> s.alphaFunc;
            case GL_ALPHA_TEST_REF -> s.alphaRef;
            case GL_SHADE_MODEL -> s.shadeModel;
            case GL_CULL_FACE_MODE -> s.cullFaceMode;
            case GL_FRONT_FACE -> s.frontFace;
            case GL_LINE_WIDTH -> s.lineWidth;
            case GL_POINT_SIZE -> 1;
            case GL_FOG_DENSITY -> s.fogDensity;
            case GL_FOG_START -> s.fogStart;
            case GL_FOG_END -> s.fogEnd;
            case GL_FOG_MODE -> s.fogMode;
            case GL_POLYGON_OFFSET_FACTOR -> s.polygonOffsetFactor;
            case GL_POLYGON_OFFSET_UNITS -> s.polygonOffsetUnits;
            case GL_LOGIC_OP_MODE -> s.logicOp;
            case GL_UNPACK_ALIGNMENT -> Textures.unpackAlignment;
            case GL_PACK_ALIGNMENT -> Textures.packAlignment;
            case GL_UNPACK_ROW_LENGTH -> Textures.unpackRowLength;
            case GL_ARRAY_BUFFER_BINDING -> Geometry.arrayBuffer == null ? 0 : Geometry.arrayBuffer.id;
            case GL_ELEMENT_ARRAY_BUFFER_BINDING -> Geometry.elementBuffer == null ? 0 : Geometry.elementBuffer.id;
            case GL_MAJOR_VERSION -> 1;
            case GL_MINOR_VERSION -> 4;
            case GL_NUM_EXTENSIONS -> extensions().size();
            case GL_MAX_ELEMENTS_VERTICES, GL_MAX_ELEMENTS_INDICES -> 1 << 20;
            case GL_DOUBLEBUFFER -> 1;
            case GL_DRAW_BUFFER, GL_READ_BUFFER -> Framebuffers.boundFramebuffer() == 0 ? GL_BACK : GL_COLOR_ATTACHMENT0;
            case GL_FRAMEBUFFER_BINDING, GL_READ_FRAMEBUFFER_BINDING -> Framebuffers.boundFramebuffer();
            case GL_RENDERBUFFER_BINDING -> Framebuffers.boundRenderbuffer();
            case GL_MAX_DRAW_BUFFERS, GL_MAX_COLOR_ATTACHMENTS -> 1;
            case GL_MAX_VERTEX_ATTRIBS -> 16;
            default -> 0;
        };
    }

    private static int put(float[] out, float... v) {
        System.arraycopy(v, 0, out, 0, v.length);
        return v.length;
    }

    /**
     * The four values at the buffer's position (0, 0, 0, 1 for those it lacks). In a scratch array unless a display
     * list is being compiled, which keeps the array in its command: the functions that take it copy it.
     */
    private static float[] vec4(FloatBuffer params) {
        float[] v = Geometry.compiling != null ? new float[4] : vec4;
        v[0] = 0f;
        v[1] = 0f;
        v[2] = 0f;
        v[3] = 1f;
        int p = params.position();
        for (int i = 0; i < 4 && p + i < params.limit(); i++) {
            v[i] = params.get(p + i);
        }
        return v;
    }
}
