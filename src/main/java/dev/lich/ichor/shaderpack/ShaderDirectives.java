package dev.lich.ichor.shaderpack;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a pack's fragment shaders tell the mod about its buffers and shadow map, as OptiFine reads it: constants
 * ({@code const int colortex1Format = RGBA16F;}, often inside a comment, as the names mean nothing to GLSL),
 * comments ({@code /* DRAWBUFFERS:012 *}{@code /}) and which textures they declare. Only lines in effect count; the last
 * program to set something decides.
 */
public final class ShaderDirectives {
    /** The colour buffers there can be (OptiFine 1.8.9 has 8, Iris 16). */
    public static final int COLOR_BUFFERS = 16;

    private static final Pattern UNIFORM = Pattern.compile("^\\s*(?:layout\\s*\\([^)]*\\)\\s*)?uniform\\s+(?:(?:highp|mediump|lowp)\\s+)?\\w+\\s+([^;]+);.*");
    private static final Pattern IMAGE = Pattern.compile("\\buniform\\s+(?:layout\\s*\\([^)]*\\)\\s*)?(?:\\w+\\s+)*[iu]?image\\w*\\s+(\\w+)");
    private static final Pattern CONST = Pattern.compile("^\\s*const\\s+(int|float|bool|vec4)\\s+(\\w+)\\s*=\\s*([^;]+?)\\s*;.*");
    private static final Pattern COMMENT = Pattern.compile("^\\s*(?:/\\*|//)?\\s*([A-Z0-9]+):\\s*([\\w,]+)\\s*(?:\\*/.*)?$");
    private static final List<String> OLD_COLOR_NAMES = List.of("gcolor", "gdepth", "gnormal", "composite", "gaux1", "gaux2", "gaux3", "gaux4");

    /** The colour buffers' formats by OpenGL's names without the {@code GL_}; null for the default, RGBA8. */
    public final String[] formats = new String[COLOR_BUFFERS];
    /** Whether a buffer is cleared before the world is drawn, and the colour if it's not the default. */
    public final boolean[] clear = new boolean[COLOR_BUFFERS];
    public final float[][] clearColors = new float[COLOR_BUFFERS][];
    /** How many colour buffers, depth textures (0: with everything, 1: without translucent, 2: without the hand) are used. */
    public int colorBuffers = 4;
    public int depthTextures = 1;

    /** Shadow depth textures (0: with translucent, 1: without) and colour buffers used; no shadow map if both are 0. */
    public int shadowDepthTextures;
    public int shadowColorBuffers;
    public int shadowResolution = 1024;
    /** Half the width of what the shadow map covers, in blocks; with a field of view, a perspective one instead. */
    public float shadowDistance = 160;
    public float shadowFov = Float.NaN;
    public float shadowDistanceRenderMul = -1;
    public float shadowIntervalSize = 2;
    public final boolean[] shadowHardwareFiltering = new boolean[2];
    public final boolean[] shadowMipmap = new boolean[2];
    public final boolean[] shadowNearest = new boolean[2];
    public final boolean[] shadowColorMipmap = new boolean[2];
    public final boolean[] shadowColorNearest = new boolean[2];
    /** The shadow colour buffers' formats (null: RGBA8), whether each is cleared, and to what if not to white. */
    public final String[] shadowColorFormats = new String[2];
    public final boolean[] shadowColorClear = {true, true};
    public final float[][] shadowColorClearColors = new float[2][];

    /** How far around the camera everything is drawn into the shadow map with {@code shadow.culling=reversed}, or 0. */
    public float voxelDistance;
    /** The colour buffers and the shadow map's that programs write as images ({@code colorimg1}), a bit each. */
    public int colorImages;
    public int shadowColorImages;

    public float sunPathRotation;
    public float wetnessHalflife = 600;
    public float drynessHalflife = 200;
    public float eyeBrightnessHalflife = 10;
    public float centerDepthHalflife = 1;
    public boolean centerDepthSmooth;
    /** How dark smooth lighting's corners are, 0 to 1, or -1 for the game's. */
    public float ambientOcclusionLevel = -1;
    /** The noise texture's size, or 0 without one. */
    public int noiseResolution;

    ShaderDirectives() {
        Arrays.fill(clear, true);
    }

    /** The colour buffer a name means ({@code colortex1}, {@code gdepth}), or -1. */
    public static int colorBuffer(String name) {
        int old = OLD_COLOR_NAMES.indexOf(name);
        return old >= 0 ? old : index(name, "colortex", COLOR_BUFFERS);
    }

    private static int index(String name, String prefix, int count) {
        if (!name.startsWith(prefix) || name.length() == prefix.length() || name.length() > prefix.length() + 2) {
            return -1;
        }
        int n = 0;
        for (int i = prefix.length(); i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            n = n * 10 + c - '0';
        }
        return n < count ? n : -1;
    }

    /** Takes a line of a program's fragment shader that's in effect. */
    void line(String line, PackProgram program) {
        if (line.contains("image") && line.contains("uniform")) {
            Matcher m = IMAGE.matcher(line);
            if (m.find()) {
                image(m.group(1));
                return;
            }
        }
        if (line.contains("uniform")) {
            Matcher m = UNIFORM.matcher(line);
            if (m.matches()) {
                for (String name : m.group(1).split(",")) {
                    uniform(name.replaceAll("\\[.*", "").trim());
                }
                return;
            }
        }
        if (line.contains("const")) {
            Matcher m = CONST.matcher(line);
            if (m.matches()) {
                try {
                    constant(m.group(1), m.group(2), m.group(3), program);
                } catch (NumberFormatException e) {
                    // An expression: code, not a directive.
                }
                return;
            }
        }
        if (line.indexOf(':') >= 0) {
            Matcher m = COMMENT.matcher(line);
            if (m.matches()) {
                try {
                    comment(m.group(1), m.group(2), program);
                } catch (NumberFormatException e) {
                    // Some other comment.
                }
            }
        }
    }

    private void image(String name) {
        int n = index(name, "colorimg", COLOR_BUFFERS);
        if (n >= 0) {
            colorBuffers = Math.max(colorBuffers, n + 1);
            colorImages |= 1 << n;
        } else if ((n = index(name, "shadowcolorimg", 2)) >= 0) {
            shadowColorBuffers = Math.max(shadowColorBuffers, n + 1);
            shadowColorImages |= 1 << n;
        }
    }

    private void uniform(String name) {
        int n;
        if (name.equals("shadow") || name.equals("shadowtex0")) {
            shadowDepthTextures = Math.max(shadowDepthTextures, 1);
        } else if (name.equals("watershadow") || name.equals("shadowtex1")) {
            shadowDepthTextures = 2;
        } else if (name.equals("shadowcolor")) {
            shadowColorBuffers = Math.max(shadowColorBuffers, 1);
        } else if ((n = index(name, "shadowcolor", 2)) >= 0) {
            shadowColorBuffers = Math.max(shadowColorBuffers, n + 1);
        } else if ((n = index(name, "depthtex", 3)) >= 0) {
            depthTextures = Math.max(depthTextures, n + 1);
        } else if (name.equals("centerDepthSmooth")) {
            centerDepthSmooth = true;
        } else if ((n = colorBuffer(name)) >= 0) {
            colorBuffers = Math.max(colorBuffers, n + 1);
            if (name.equals("gdepth") && formats[1] == null) {
                // Packs that call it by its old name keep depth there, which 8 bits can't hold.
                formats[1] = "RGBA32F";
            }
        }
    }

    private void constant(String type, String name, String value, PackProgram program) {
        ProgramId.Stage stage = program.id.stage();
        boolean pass = stage.passes();
        switch (type) {
            case "int" -> {
                if (name.endsWith("Format")) {
                    int buffer = colorBuffer(name.substring(0, name.length() - "Format".length()));
                    int shadow = index(name.substring(0, name.length() - "Format".length()), "shadowcolor", 2);
                    if (buffer >= 0 && value.matches("[A-Z][A-Z0-9_]*")) {
                        formats[buffer] = value;
                    } else if (shadow >= 0 && value.matches("[A-Z][A-Z0-9_]*")) {
                        shadowColorFormats[shadow] = value;
                    }
                } else if (name.equals("shadowMapResolution")) {
                    shadowResolution = Integer.parseInt(value);
                } else if (name.equals("noiseTextureResolution")) {
                    noiseResolution = Integer.parseInt(value);
                }
            }
            case "float" -> {
                switch (name) {
                    case "shadowMapFov" -> shadowFov = Float.parseFloat(value);
                    case "shadowDistance" -> {
                        shadowDistance = Float.parseFloat(value);
                        shadowFov = Float.NaN;
                    }
                    case "shadowDistanceRenderMul" -> shadowDistanceRenderMul = Float.parseFloat(value);
                    case "shadowIntervalSize" -> shadowIntervalSize = Float.parseFloat(value);
                    case "wetnessHalflife" -> wetnessHalflife = Float.parseFloat(value);
                    case "drynessHalflife" -> drynessHalflife = Float.parseFloat(value);
                    case "eyeBrightnessHalflife" -> eyeBrightnessHalflife = Float.parseFloat(value);
                    case "centerDepthHalflife" -> centerDepthHalflife = Float.parseFloat(value);
                    case "voxelDistance" -> voxelDistance = Float.parseFloat(value);
                    case "sunPathRotation" -> sunPathRotation = Float.parseFloat(value);
                    case "ambientOcclusionLevel" -> ambientOcclusionLevel = Math.clamp(Float.parseFloat(value), 0.0F, 1.0F);
                    default -> {
                    }
                }
            }
            case "bool" -> {
                boolean on = value.equals("true");
                int shadow = name.endsWith("Clear") ? index(name.substring(0, name.length() - "Clear".length()), "shadowcolor", 2) : -1;
                if (shadow >= 0) {
                    shadowColorClear[shadow] = on;
                } else if (name.endsWith("Clear") && pass) {
                    int buffer = colorBuffer(name.substring(0, name.length() - "Clear".length()));
                    if (buffer >= 0 && !on) {
                        clear[buffer] = false;
                    }
                } else if (name.endsWith("MipmapEnabled") && (pass || stage == ProgramId.Stage.FINAL)) {
                    int buffer = colorBuffer(name.substring(0, name.length() - "MipmapEnabled".length()));
                    if (buffer >= 0 && on) {
                        program.mipmaps |= 1 << buffer;
                    }
                } else if (on) {
                    shadowSwitch(name);
                }
            }
            default -> {
                if (name.endsWith("ClearColor")) {
                    String of = name.substring(0, name.length() - "ClearColor".length());
                    int buffer = pass ? colorBuffer(of) : -1;
                    int shadow = index(of, "shadowcolor", 2);
                    String[] parts = value.replaceFirst("^vec4\\s*\\(", "").replaceFirst("\\)\\s*$", "").split(",");
                    if ((buffer >= 0 || shadow >= 0) && parts.length == 4) {
                        float[] color = new float[4];
                        for (int i = 0; i < 4; i++) {
                            color[i] = Float.parseFloat(parts[i].trim());
                        }
                        if (shadow >= 0) {
                            shadowColorClearColors[shadow] = color;
                        } else {
                            clearColors[buffer] = color;
                        }
                    }
                }
            }
        }
    }

    private void shadowSwitch(String name) {
        switch (name) {
            case "generateShadowMipmap" -> Arrays.fill(shadowMipmap, true);
            case "generateShadowColorMipmap" -> Arrays.fill(shadowColorMipmap, true);
            case "shadowHardwareFiltering" -> Arrays.fill(shadowHardwareFiltering, true);
            case "shadowHardwareFiltering0" -> shadowHardwareFiltering[0] = true;
            case "shadowHardwareFiltering1" -> shadowHardwareFiltering[1] = true;
            case "shadowtex0Mipmap", "shadowtexMipmap" -> shadowMipmap[0] = true;
            case "shadowtex1Mipmap" -> shadowMipmap[1] = true;
            case "shadowcolor0Mipmap", "shadowColor0Mipmap" -> shadowColorMipmap[0] = true;
            case "shadowcolor1Mipmap", "shadowColor1Mipmap" -> shadowColorMipmap[1] = true;
            case "shadowtex0Nearest", "shadowtexNearest", "shadow0MinMagNearest" -> shadowNearest[0] = true;
            case "shadowtex1Nearest", "shadow1MinMagNearest" -> shadowNearest[1] = true;
            case "shadowcolor0Nearest", "shadowColor0Nearest", "shadowColor0MinMagNearest" -> shadowColorNearest[0] = true;
            case "shadowcolor1Nearest", "shadowColor1Nearest", "shadowColor1MinMagNearest" -> shadowColorNearest[1] = true;
            default -> {
            }
        }
    }

    private void comment(String name, String value, PackProgram program) {
        switch (name) {
            case "DRAWBUFFERS" -> {
                if (value.matches("[0-9N]+")) {
                    drawBuffers(value.chars().map(c -> c == 'N' ? -1 : c - '0').toArray(), program);
                }
            }
            case "RENDERTARGETS" -> drawBuffers(Arrays.stream(value.split(",")).mapToInt(Integer::parseInt).toArray(), program);
            // The old names of the constants.
            case "SHADOWRES" -> shadowResolution = Integer.parseInt(value);
            case "SHADOWFOV" -> shadowFov = Float.parseFloat(value);
            case "SHADOWHPL" -> {
                shadowDistance = Float.parseFloat(value);
                shadowFov = Float.NaN;
            }
            case "WETNESSHL" -> wetnessHalflife = Float.parseFloat(value);
            case "DRYNESSHL" -> drynessHalflife = Float.parseFloat(value);
            case "GAUX4FORMAT" -> formats[7] = value;
            default -> {
            }
        }
    }

    private void drawBuffers(int[] buffers, PackProgram program) {
        for (int b : buffers) {
            if (b >= COLOR_BUFFERS) {
                return;
            }
        }
        program.drawBuffers = buffers;
        if (program.id.stage() == ProgramId.Stage.SHADOW || program.id.stage() == ProgramId.Stage.SHADOWCOMP) {
            return;
        }
        for (int b : buffers) {
            colorBuffers = Math.max(colorBuffers, b + 1);
        }
    }
}
