package dev.lich.ichor.gl;

import static dev.lich.ichor.gl.GLC.*;

/**
 * The fixed-function OpenGL state the game sets: everything a draw depends on. The renderer turns it into a
 * Vulkan pipeline (blending, depth, culling: {@link #pipelineDirty}), the shaders' uniform block (fog,
 * lighting, texture environment: {@link #uniformDirty}), each draw's own data (the modelview matrix; the
 * projection is in the uniform block: {@link #matrixDirty}) and bindings. A dirty flag is set by whoever
 * changes a field of its group and cleared by the renderer.
 */
public final class State {
    /** Texture units with state; the shaders sample the first {@link #SAMPLED_UNITS}. */
    public static final int UNITS = 4;
    public static final int SAMPLED_UNITS = 2;
    public static final int LIGHTS = 2;

    // --- matrices ---
    public final MatrixStack modelview = new MatrixStack(64);
    public final MatrixStack projection = new MatrixStack(16);
    public final MatrixStack[] texture = {new MatrixStack(8), new MatrixStack(8), new MatrixStack(8), new MatrixStack(8)};
    public int matrixMode = GL_MODELVIEW;
    public int activeTexture;

    // --- capabilities ---
    public boolean alphaTest, blend, depthTest, cullFace, lighting, colorMaterial, fog, polygonOffsetFill, polygonOffsetLine,
            normalize, rescaleNormal, scissorTest, colorLogicOp, stencilTest;
    public final boolean[] light = new boolean[8];
    public final boolean[] texture2D = new boolean[UNITS];
    public final boolean[][] texGen = new boolean[UNITS][4];

    // --- per-fragment ---
    public int alphaFunc = GL_ALWAYS;
    public float alphaRef;
    public int blendSrcRgb = GL_ONE, blendDstRgb = GL_ZERO, blendSrcAlpha = GL_ONE, blendDstAlpha = GL_ZERO;
    public int blendEquation = GL_FUNC_ADD;
    public int depthFunc = GL_LESS;
    public boolean depthMask = true;
    public float clearDepth = 1f;
    public float depthNear, depthFar = 1f;
    public boolean maskRed = true, maskGreen = true, maskBlue = true, maskAlpha = true;
    public final float[] clearColor = new float[4];
    public int logicOp = GL_COPY;

    // --- current vertex attributes ---
    public final float[] color = {1f, 1f, 1f, 1f};
    public final float[] normal = {0f, 0f, 1f};
    public final float[][] texCoord = {{0f, 0f, 0f, 1f}, {0f, 0f, 0f, 1f}, {0f, 0f, 0f, 1f}, {0f, 0f, 0f, 1f}};

    // --- rasterization ---
    public int cullFaceMode = GL_BACK;
    public int frontFace = GL_CCW;
    public int polygonMode = GL_FILL;
    public float polygonOffsetFactor, polygonOffsetUnits;
    public float lineWidth = 1f;
    public int shadeModel = GL_SMOOTH;
    public int viewportX, viewportY, viewportWidth, viewportHeight;
    public int scissorX, scissorY, scissorWidth, scissorHeight;

    // --- fog ---
    public int fogMode = GL_EXP;
    public float fogDensity = 1f, fogStart, fogEnd = 1f;
    public final float[] fogColor = new float[4];
    public int fogDistanceMode = GL_EYE_PLANE_ABSOLUTE_NV;

    // --- lighting ---
    public final float[] lightModelAmbient = {0.2f, 0.2f, 0.2f, 1f};
    /** In eye space, as OpenGL keeps them: transformed by the modelview matrix of the moment they were set. */
    public final float[][] lightPosition = {{0f, 0f, 1f, 0f}, {0f, 0f, 1f, 0f}};
    public final float[][] lightDiffuse = {{1f, 1f, 1f, 1f}, {0f, 0f, 0f, 1f}};
    public final float[][] lightAmbient = {{0f, 0f, 0f, 1f}, {0f, 0f, 0f, 1f}};
    public final float[] materialAmbient = {0.2f, 0.2f, 0.2f, 1f};
    public final float[] materialDiffuse = {0.8f, 0.8f, 0.8f, 1f};
    public final float[] materialEmission = {0f, 0f, 0f, 1f};
    public int colorMaterialMode = GL_AMBIENT_AND_DIFFUSE;

    // --- texture environment, per unit ---
    public final int[] envMode = {GL_MODULATE, GL_MODULATE, GL_MODULATE, GL_MODULATE};
    public final float[][] envColor = new float[UNITS][4];
    public final int[] combineRgb = {GL_MODULATE, GL_MODULATE, GL_MODULATE, GL_MODULATE};
    public final int[] combineAlpha = {GL_MODULATE, GL_MODULATE, GL_MODULATE, GL_MODULATE};
    public final int[][] sourceRgb = new int[UNITS][];
    public final int[][] operandRgb = new int[UNITS][];
    public final int[][] sourceAlpha = new int[UNITS][];
    public final int[][] operandAlpha = new int[UNITS][];
    public final float[] rgbScale = {1f, 1f, 1f, 1f};
    public final float[] alphaScale = {1f, 1f, 1f, 1f};

    // --- texture coordinate generation, per unit and coordinate (S, T, R, Q) ---
    public final int[][] texGenMode = new int[UNITS][4];
    public final float[][][] objectPlane = new float[UNITS][4][4];
    /** In eye space: multiplied by the inverse modelview matrix of the moment they were set. */
    public final float[][][] eyePlane = new float[UNITS][4][4];

    // --- bindings ---
    public final GLTexture[] boundTexture = new GLTexture[UNITS];
    /** The GLSL program glUseProgram made current, or null for the fixed-function pipeline. */
    public Programs.Program program;

    // --- what changed since the renderer last looked ---
    public boolean pipelineDirty = true, uniformDirty = true, matrixDirty = true, constantsDirty = true, texturesDirty = true,
            viewportDirty = true, scissorDirty = true, depthBiasDirty = true, lineWidthDirty = true;

    public State() {
        for (int unit = 0; unit < UNITS; unit++) {
            sourceRgb[unit] = new int[]{GL_TEXTURE_SOURCE, GL_PREVIOUS, GL_CONSTANT};
            sourceAlpha[unit] = new int[]{GL_TEXTURE_SOURCE, GL_PREVIOUS, GL_CONSTANT};
            operandRgb[unit] = new int[]{GL_SRC_COLOR, GL_SRC_COLOR, GL_SRC_ALPHA};
            operandAlpha[unit] = new int[]{GL_SRC_ALPHA, GL_SRC_ALPHA, GL_SRC_ALPHA};
            for (int coordinate = 0; coordinate < 4; coordinate++) {
                texGenMode[unit][coordinate] = GL_EYE_LINEAR;
            }
            objectPlane[unit][0][0] = 1f;
            objectPlane[unit][1][1] = 1f;
            eyePlane[unit][0][0] = 1f;
            eyePlane[unit][1][1] = 1f;
        }
    }

    /** The stack glMatrixMode selected. */
    public MatrixStack currentStack() {
        return switch (matrixMode) {
            case GL_PROJECTION -> projection;
            case GL_TEXTURE -> texture[activeTexture];
            default -> modelview;
        };
    }

    /** Marks what a change to the current matrix stack invalidates. */
    public void matrixChanged() {
        if (matrixMode == GL_TEXTURE) {
            uniformDirty = true;
        } else {
            matrixDirty = true;
        }
    }

    public void everythingDirty() {
        pipelineDirty = uniformDirty = matrixDirty = constantsDirty = texturesDirty = true;
        viewportDirty = scissorDirty = depthBiasDirty = lineWidthDirty = true;
    }

    /**
     * What glPushAttrib saves: a copy of the server state the mask's groups cover. Matrices, client state and
     * the textures' own parameters aren't part of any group this keeps.
     */
    public static final class Saved {
        final int mask;
        final State copy = new State();

        Saved(int mask) {
            this.mask = mask;
        }
    }

    public Saved save(int mask) {
        Saved saved = new Saved(mask);
        copyGroups(this, saved.copy, mask);
        return saved;
    }

    public void restore(Saved saved) {
        copyGroups(saved.copy, this, saved.mask);
        everythingDirty();
    }

    private static void copyGroups(State from, State to, int mask) {
        boolean enable = (mask & GL_ENABLE_BIT) != 0;
        if (enable || (mask & GL_COLOR_BUFFER_BIT) != 0) {
            to.alphaTest = from.alphaTest;
            to.blend = from.blend;
            to.colorLogicOp = from.colorLogicOp;
        }
        if ((mask & GL_COLOR_BUFFER_BIT) != 0) {
            to.alphaFunc = from.alphaFunc;
            to.alphaRef = from.alphaRef;
            to.blendSrcRgb = from.blendSrcRgb;
            to.blendDstRgb = from.blendDstRgb;
            to.blendSrcAlpha = from.blendSrcAlpha;
            to.blendDstAlpha = from.blendDstAlpha;
            to.blendEquation = from.blendEquation;
            to.maskRed = from.maskRed;
            to.maskGreen = from.maskGreen;
            to.maskBlue = from.maskBlue;
            to.maskAlpha = from.maskAlpha;
            to.logicOp = from.logicOp;
            System.arraycopy(from.clearColor, 0, to.clearColor, 0, 4);
        }
        if (enable || (mask & GL_DEPTH_BUFFER_BIT) != 0) {
            to.depthTest = from.depthTest;
        }
        if ((mask & GL_DEPTH_BUFFER_BIT) != 0) {
            to.depthFunc = from.depthFunc;
            to.depthMask = from.depthMask;
            to.clearDepth = from.clearDepth;
        }
        if (enable || (mask & GL_STENCIL_BUFFER_BIT) != 0) {
            to.stencilTest = from.stencilTest;
        }
        if ((mask & GL_CURRENT_BIT) != 0) {
            System.arraycopy(from.color, 0, to.color, 0, 4);
            System.arraycopy(from.normal, 0, to.normal, 0, 3);
            for (int unit = 0; unit < UNITS; unit++) {
                System.arraycopy(from.texCoord[unit], 0, to.texCoord[unit], 0, 4);
            }
        }
        if (enable || (mask & GL_POLYGON_BIT) != 0) {
            to.cullFace = from.cullFace;
            to.polygonOffsetFill = from.polygonOffsetFill;
            to.polygonOffsetLine = from.polygonOffsetLine;
        }
        if ((mask & GL_POLYGON_BIT) != 0) {
            to.cullFaceMode = from.cullFaceMode;
            to.frontFace = from.frontFace;
            to.polygonMode = from.polygonMode;
            to.polygonOffsetFactor = from.polygonOffsetFactor;
            to.polygonOffsetUnits = from.polygonOffsetUnits;
        }
        if ((mask & GL_LINE_BIT) != 0) {
            to.lineWidth = from.lineWidth;
        }
        if (enable || (mask & GL_LIGHTING_BIT) != 0) {
            to.lighting = from.lighting;
            to.colorMaterial = from.colorMaterial;
            System.arraycopy(from.light, 0, to.light, 0, from.light.length);
        }
        if ((mask & GL_LIGHTING_BIT) != 0) {
            to.shadeModel = from.shadeModel;
            to.colorMaterialMode = from.colorMaterialMode;
            System.arraycopy(from.lightModelAmbient, 0, to.lightModelAmbient, 0, 4);
            System.arraycopy(from.materialAmbient, 0, to.materialAmbient, 0, 4);
            System.arraycopy(from.materialDiffuse, 0, to.materialDiffuse, 0, 4);
            System.arraycopy(from.materialEmission, 0, to.materialEmission, 0, 4);
            for (int i = 0; i < LIGHTS; i++) {
                System.arraycopy(from.lightPosition[i], 0, to.lightPosition[i], 0, 4);
                System.arraycopy(from.lightDiffuse[i], 0, to.lightDiffuse[i], 0, 4);
                System.arraycopy(from.lightAmbient[i], 0, to.lightAmbient[i], 0, 4);
            }
        }
        if (enable || (mask & GL_FOG_BIT) != 0) {
            to.fog = from.fog;
        }
        if ((mask & GL_FOG_BIT) != 0) {
            to.fogMode = from.fogMode;
            to.fogDensity = from.fogDensity;
            to.fogStart = from.fogStart;
            to.fogEnd = from.fogEnd;
            to.fogDistanceMode = from.fogDistanceMode;
            System.arraycopy(from.fogColor, 0, to.fogColor, 0, 4);
        }
        if ((mask & GL_VIEWPORT_BIT) != 0) {
            to.viewportX = from.viewportX;
            to.viewportY = from.viewportY;
            to.viewportWidth = from.viewportWidth;
            to.viewportHeight = from.viewportHeight;
            to.depthNear = from.depthNear;
            to.depthFar = from.depthFar;
        }
        if (enable || (mask & GL_SCISSOR_BIT) != 0) {
            to.scissorTest = from.scissorTest;
        }
        if ((mask & GL_SCISSOR_BIT) != 0) {
            to.scissorX = from.scissorX;
            to.scissorY = from.scissorY;
            to.scissorWidth = from.scissorWidth;
            to.scissorHeight = from.scissorHeight;
        }
        if (enable || (mask & GL_TRANSFORM_BIT) != 0) {
            to.normalize = from.normalize;
            to.rescaleNormal = from.rescaleNormal;
        }
        if ((mask & GL_TRANSFORM_BIT) != 0) {
            to.matrixMode = from.matrixMode;
        }
        if (enable || (mask & GL_TEXTURE_BIT) != 0) {
            System.arraycopy(from.texture2D, 0, to.texture2D, 0, UNITS);
            for (int unit = 0; unit < UNITS; unit++) {
                System.arraycopy(from.texGen[unit], 0, to.texGen[unit], 0, 4);
            }
        }
        if ((mask & GL_TEXTURE_BIT) != 0) {
            to.activeTexture = from.activeTexture;
            System.arraycopy(from.boundTexture, 0, to.boundTexture, 0, UNITS);
            System.arraycopy(from.envMode, 0, to.envMode, 0, UNITS);
            System.arraycopy(from.combineRgb, 0, to.combineRgb, 0, UNITS);
            System.arraycopy(from.combineAlpha, 0, to.combineAlpha, 0, UNITS);
            System.arraycopy(from.rgbScale, 0, to.rgbScale, 0, UNITS);
            System.arraycopy(from.alphaScale, 0, to.alphaScale, 0, UNITS);
            for (int unit = 0; unit < UNITS; unit++) {
                System.arraycopy(from.envColor[unit], 0, to.envColor[unit], 0, 4);
                System.arraycopy(from.sourceRgb[unit], 0, to.sourceRgb[unit], 0, 3);
                System.arraycopy(from.operandRgb[unit], 0, to.operandRgb[unit], 0, 3);
                System.arraycopy(from.sourceAlpha[unit], 0, to.sourceAlpha[unit], 0, 3);
                System.arraycopy(from.operandAlpha[unit], 0, to.operandAlpha[unit], 0, 3);
                System.arraycopy(from.texGenMode[unit], 0, to.texGenMode[unit], 0, 4);
                for (int coordinate = 0; coordinate < 4; coordinate++) {
                    System.arraycopy(from.objectPlane[unit][coordinate], 0, to.objectPlane[unit][coordinate], 0, 4);
                    System.arraycopy(from.eyePlane[unit][coordinate], 0, to.eyePlane[unit][coordinate], 0, 4);
                }
            }
        }
    }
}
