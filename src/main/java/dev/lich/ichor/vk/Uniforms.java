package dev.lich.ichor.vk;

import dev.lich.ichor.gl.GLTexture;
import dev.lich.ichor.gl.State;

import static dev.lich.ichor.gl.GLC.*;
import static org.lwjgl.system.MemoryUtil.memPutFloat;
import static org.lwjgl.system.MemoryUtil.memPutInt;

/**
 * Writes the shaders' {@code Fixed} uniform block (std140; see {@code fixed.vert}) from the OpenGL state, and
 * each draw's own data. Enums become the small codes the shaders switch on.
 */
final class Uniforms {
    static final int SIZE = 752;
    /**
     * A draw's own data, which the vertex shader reads as instance attributes (locations 5 to 11): the modelview
     * matrix, the current color, the attribute bits at {@link #DRAW_ATTRIBUTES} and the current lightmap
     * coordinate at {@link #DRAW_TEX_COORD_1}.
     */
    static final int DRAW_SIZE = 96;
    static final int DRAW_COLOR = 64;
    static final int DRAW_ATTRIBUTES = 80;
    static final int DRAW_TEX_COORD_1 = 88;

    static final int PROJECTION = 0;
    static final int TEXTURE_MATRIX = 64;
    static final int NORMAL = 192;
    static final int TEX_COORD = 208;
    static final int FOG_COLOR = 240;
    static final int FOG = 256;
    static final int LIGHT_MODEL_AMBIENT = 272;
    static final int LIGHT_POSITION = 288;
    static final int LIGHT_DIFFUSE = 320;
    static final int LIGHT_AMBIENT = 352;
    static final int MATERIAL_AMBIENT = 384;
    static final int MATERIAL_DIFFUSE = 400;
    static final int MATERIAL_EMISSION = 416;
    static final int ENV_COLOR = 432;
    static final int SCALE = 464;
    static final int ENV = 496;
    static final int SOURCE_RGB = 528;
    static final int SOURCE_ALPHA = 560;
    static final int FLAGS = 592;
    static final int ALPHA_REF = 608;
    static final int OBJECT_PLANE = 624;
    static final int EYE_PLANE = 688;

    // flags.x
    static final int LIGHTING = 1;
    static final int LIGHT0 = 2;
    static final int COLOR_MATERIAL = 8;
    static final int RADIAL_FOG = 64;

    private Uniforms() {
    }

    /** Whether texture unit {@code unit} samples: enabled, with a texture that has an image. */
    static boolean samples(State s, int unit) {
        GLTexture texture = s.boundTexture[unit];
        return s.texture2D[unit] && texture != null && texture.image != null;
    }

    static void write(State s, long a) {
        putMatrix(a + PROJECTION, s.projection.top);
        for (int unit = 0; unit < 2; unit++) {
            putMatrix(a + TEXTURE_MATRIX + unit * 64L, s.texture[unit].top);
            putVec(a + TEX_COORD + unit * 16L, s.texCoord[unit]);
            putVec(a + ENV_COLOR + unit * 16L, s.envColor[unit]);
            memPutFloat(a + SCALE + unit * 16L, s.rgbScale[unit]);
            memPutFloat(a + SCALE + unit * 16L + 4, s.alphaScale[unit]);
            long env = a + ENV + unit * 16L;
            memPutInt(env, envMode(s.envMode[unit]));
            memPutInt(env + 4, combine(s.combineRgb[unit]));
            memPutInt(env + 8, combine(s.combineAlpha[unit]));
            boolean on = samples(s, unit);
            memPutInt(env + 12, (on ? 1 : 0) | (on ? s.boundTexture[unit].baseFormat << 1 : 0));
            putSources(a + SOURCE_RGB + unit * 16L, s.sourceRgb[unit], s.operandRgb[unit], unit);
            putSources(a + SOURCE_ALPHA + unit * 16L, s.sourceAlpha[unit], s.operandAlpha[unit], unit);
        }
        memPutFloat(a + NORMAL, s.normal[0]);
        memPutFloat(a + NORMAL + 4, s.normal[1]);
        memPutFloat(a + NORMAL + 8, s.normal[2]);
        memPutFloat(a + NORMAL + 12, s.normalize ? 0f : s.rescaleNormal ? 1f : 2f); // How fixed.vert scales normals.
        putVec(a + FOG_COLOR, s.fogColor);
        memPutFloat(a + FOG, !s.fog ? 0f : switch (s.fogMode) {
            case GL_LINEAR -> 1f;
            case GL_EXP2 -> 3f;
            default -> 2f;
        });
        memPutFloat(a + FOG + 4, s.fogDensity);
        memPutFloat(a + FOG + 8, s.fogStart);
        memPutFloat(a + FOG + 12, s.fogEnd == s.fogStart ? s.fogStart + 1e-4f : s.fogEnd);
        putVec(a + LIGHT_MODEL_AMBIENT, s.lightModelAmbient);
        for (int i = 0; i < State.LIGHTS; i++) {
            putVec(a + LIGHT_POSITION + i * 16L, s.lightPosition[i]);
            putVec(a + LIGHT_DIFFUSE + i * 16L, s.lightDiffuse[i]);
            putVec(a + LIGHT_AMBIENT + i * 16L, s.lightAmbient[i]);
        }
        putVec(a + MATERIAL_AMBIENT, s.materialAmbient);
        putVec(a + MATERIAL_DIFFUSE, s.materialDiffuse);
        putVec(a + MATERIAL_EMISSION, s.materialEmission);

        int features = 0;
        if (s.lighting) {
            features |= LIGHTING;
            for (int i = 0; i < State.LIGHTS; i++) {
                if (s.light[i]) {
                    features |= LIGHT0 << i;
                }
            }
            if (s.colorMaterial) {
                features |= COLOR_MATERIAL;
            }
        }
        if (s.fogDistanceMode == GL_EYE_RADIAL_NV) {
            features |= RADIAL_FOG;
        }
        memPutInt(a + FLAGS, features);
        memPutInt(a + FLAGS + 4, s.alphaTest ? alphaFunction(s.alphaFunc) : 0);
        int texGen = 0;
        if (samples(s, 0)) {
            for (int coordinate = 0; coordinate < 4; coordinate++) {
                if (s.texGen[0][coordinate]) {
                    int mode = switch (s.texGenMode[0][coordinate]) {
                        case GL_OBJECT_LINEAR -> 1;
                        case GL_EYE_LINEAR -> 2;
                        default -> 0;
                    };
                    texGen |= mode << (coordinate * 2);
                }
            }
        }
        memPutInt(a + FLAGS + 8, texGen);
        memPutInt(a + FLAGS + 12, 0);
        memPutFloat(a + ALPHA_REF, s.alphaRef);
        for (int coordinate = 0; coordinate < 4; coordinate++) {
            putVec(a + OBJECT_PLANE + coordinate * 16L, s.objectPlane[0][coordinate]);
            putVec(a + EYE_PLANE + coordinate * 16L, s.eyePlane[0][coordinate]);
        }
    }

    /** Writes a draw's own data ({@link #DRAW_SIZE} bytes, front to back: the target is write-combined memory). */
    static void writeDraw(State s, float[] modelview, int attributes, long a) {
        putMatrix(a, modelview);
        putVec(a + DRAW_COLOR, s.color);
        memPutInt(a + DRAW_ATTRIBUTES, attributes);
        memPutInt(a + DRAW_ATTRIBUTES + 4, 0);
        memPutFloat(a + DRAW_TEX_COORD_1, s.texCoord[1][0]);
        memPutFloat(a + DRAW_TEX_COORD_1 + 4, s.texCoord[1][1]);
    }

    private static void putSources(long a, int[] sources, int[] operands, int unit) {
        int packed = 0;
        for (int i = 0; i < 3; i++) {
            memPutInt(a + i * 4L, source(sources[i], unit));
            packed |= operand(operands[i]) << (i * 8);
        }
        memPutInt(a + 12, packed);
    }

    private static void putMatrix(long a, float[] m) {
        for (int i = 0; i < 16; i++) {
            memPutFloat(a + i * 4L, m[i]);
        }
    }

    private static void putVec(long a, float[] v) {
        memPutFloat(a, v[0]);
        memPutFloat(a + 4, v[1]);
        memPutFloat(a + 8, v[2]);
        memPutFloat(a + 12, v[3]);
    }

    static int envMode(int mode) {
        return switch (mode) {
            case GL_REPLACE -> 1;
            case GL_ADD -> 2;
            case GL_DECAL -> 3;
            case GL_BLEND_ENV -> 4;
            case GL_COMBINE -> 5;
            default -> 0;
        };
    }

    static int combine(int function) {
        return switch (function) {
            case GL_REPLACE -> 0;
            case GL_ADD -> 2;
            case GL_ADD_SIGNED -> 3;
            case GL_INTERPOLATE -> 4;
            case GL_SUBTRACT -> 5;
            case GL_DOT3_RGB -> 6;
            case GL_DOT3_RGBA -> 7;
            default -> 1;
        };
    }

    static int source(int source, int unit) {
        return switch (source) {
            case GL_CONSTANT -> 1;
            case GL_PRIMARY_COLOR -> 2;
            case GL_PREVIOUS -> 3;
            case GL_TEXTURE0 -> 4;
            case GL_TEXTURE0 + 1 -> 5;
            default -> 0;
        };
    }

    static int operand(int operand) {
        return switch (operand) {
            case GL_ONE_MINUS_SRC_COLOR -> 1;
            case GL_SRC_ALPHA -> 2;
            case GL_ONE_MINUS_SRC_ALPHA -> 3;
            default -> 0;
        };
    }

    static int alphaFunction(int function) {
        return switch (function) {
            case GL_NEVER -> 1;
            case GL_LESS -> 2;
            case GL_EQUAL -> 3;
            case GL_LEQUAL -> 4;
            case GL_GREATER -> 5;
            case GL_NOTEQUAL -> 6;
            case GL_GEQUAL -> 7;
            default -> 0;
        };
    }
}
