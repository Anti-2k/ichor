package dev.lich.ichor.shaderpack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A setting of a shader pack, found in its source as OptiFine finds them: {@code #define NAME} (a switch, off when it's
 * commented out, and only a setting if some {@code #ifdef} asks for it), {@code #define NAME value // [a b c]}, and
 * the same for a few {@code const} names OptiFine knows. Choosing a value rewrites those lines ({@link #line}).
 */
public final class ShaderOption {
    private static final Pattern DEFINE_SWITCH = Pattern.compile("^\\s*(//)?\\s*#define\\s+([A-Za-z0-9_]+)\\s*(//.*)?$");
    private static final Pattern DEFINE_VALUE = Pattern.compile("^\\s*#define\\s+(\\w+)\\s+(-?[0-9.Ff]+|\\w+)\\s*(//.*)?$");
    private static final Pattern CONST_SWITCH = Pattern.compile("^\\s*const\\s*bool\\s*([A-Za-z0-9_]+)\\s*=\\s*(true|false)\\s*;\\s*(//.*)?$");
    private static final Pattern CONST_VALUE = Pattern.compile("^\\s*const\\s*(float|int)\\s*([A-Za-z0-9_]+)\\s*=\\s*(-?[0-9.]+f?F?)\\s*;\\s*(//.*)?$");
    private static final Pattern IFDEF = Pattern.compile("^\\s*#if(?:n)?def\\s+([A-Za-z0-9_]+)\\s*(?://.*)?$");
    private static final Pattern IF_DEFINED = Pattern.compile("\\bdefined\\s*\\(?\\s*([A-Za-z0-9_]+)");
    private static final Pattern IF = Pattern.compile("^\\s*#(?:el)?if\\s.*");

    /** The constants that are settings; any other const is just code. */
    private static final Set<String> CONSTANTS = Set.of("shadowMapResolution", "shadowMapFov", "shadowDistance",
            "shadowDistanceRenderMul", "shadowIntervalSize", "generateShadowMipmap", "generateShadowColorMipmap",
            "shadowHardwareFiltering", "shadowHardwareFiltering0", "shadowHardwareFiltering1", "shadowtex0Mipmap",
            "shadowtexMipmap", "shadowtex1Mipmap", "shadowcolor0Mipmap", "shadowColor0Mipmap", "shadowcolor1Mipmap",
            "shadowColor1Mipmap", "shadowtex0Nearest", "shadowtexNearest", "shadow0MinMagNearest", "shadowtex1Nearest",
            "shadow1MinMagNearest", "shadowcolor0Nearest", "shadowColor0Nearest", "shadowColor0MinMagNearest",
            "shadowcolor1Nearest", "shadowColor1Nearest", "shadowColor1MinMagNearest", "wetnessHalflife",
            "drynessHalflife", "eyeBrightnessHalflife", "centerDepthHalflife", "sunPathRotation",
            "ambientOcclusionLevel", "superSamplingLevel", "noiseTextureResolution");

    enum Kind { DEFINE_SWITCH, DEFINE_VALUE, CONST_SWITCH, CONST_VALUE }

    final Kind kind;
    public final String name;
    /** A constant's GLSL type. */
    private final String type;
    /** The comment after it, without the list of values. */
    String description;
    public final List<String> values;
    public final String defaultValue;
    private String value;
    /** False if two files give it different defaults: OptiFine shows it but won't change it. */
    boolean enabled = true;
    /** Whether the pack's screens show it: switches and settings with a choice, or any a screen or profile names. */
    boolean visible;

    private ShaderOption(Kind kind, String name, String type, String description, List<String> values, String value) {
        this.kind = kind;
        this.name = name;
        this.type = type;
        this.description = description;
        this.values = values;
        this.defaultValue = value;
        this.value = value;
        this.visible = switch (kind) {
            case DEFINE_SWITCH -> true;
            case CONST_SWITCH -> false;
            case DEFINE_VALUE, CONST_VALUE -> values.size() > 1;
        };
    }

    /** The setting a line declares, or null. */
    static ShaderOption parse(String line) {
        // Cheap test first: packs have tens of thousands of lines.
        boolean define = line.contains("#define");
        if (!define && !line.contains("const")) {
            return null;
        }
        if (define) {
            Matcher m = DEFINE_SWITCH.matcher(line);
            if (m.matches()) {
                return new ShaderOption(Kind.DEFINE_SWITCH, m.group(2), null, comment(m.group(3)), List.of("false", "true"),
                        String.valueOf(m.group(1) == null));
            }
            m = DEFINE_VALUE.matcher(line);
            if (m.matches()) {
                return valued(Kind.DEFINE_VALUE, m.group(1), null, m.group(2), m.group(3));
            }
            return null;
        }
        Matcher m = CONST_SWITCH.matcher(line);
        if (m.matches()) {
            return CONSTANTS.contains(m.group(1)) ? new ShaderOption(Kind.CONST_SWITCH, m.group(1), "bool", comment(m.group(3)),
                    List.of("false", "true"), m.group(2)) : null;
        }
        m = CONST_VALUE.matcher(line);
        if (m.matches() && CONSTANTS.contains(m.group(2))) {
            return valued(Kind.CONST_VALUE, m.group(2), m.group(1), m.group(3), m.group(4));
        }
        return null;
    }

    private static ShaderOption valued(Kind kind, String name, String type, String value, String comment) {
        List<String> values = new ArrayList<>();
        String description = comment;
        if (comment != null) {
            int open = comment.indexOf('[');
            int close = comment.indexOf(']', open + 1);
            if (open >= 0 && close > open) {
                String list = comment.substring(open + 1, close).trim();
                if (!list.isEmpty()) {
                    values.addAll(Arrays.asList(list.split("\\s+")));
                }
                description = comment.substring(0, open) + comment.substring(close + 1);
            }
        }
        if (!values.contains(value)) {
            values.addFirst(value);
        }
        return new ShaderOption(kind, name, type, comment(description), List.copyOf(values), value);
    }

    private static String comment(String text) {
        if (text == null) {
            return "";
        }
        String s = text.trim();
        return (s.startsWith("//") ? s.substring(2) : s).trim();
    }

    /** The names a line's {@code #ifdef}, {@code #ifndef} or {@code #if defined} asks for, added to {@code names}. */
    static void collectUses(String line, Set<String> names) {
        if (!line.contains("#")) {
            return;
        }
        Matcher m = IFDEF.matcher(line);
        if (m.matches()) {
            names.add(m.group(1));
        } else if (IF.matcher(line).matches()) {
            Matcher defined = IF_DEFINED.matcher(line);
            while (defined.find()) {
                names.add(defined.group(1));
            }
        }
    }

    public boolean isSwitch() {
        return kind == Kind.DEFINE_SWITCH || kind == Kind.CONST_SWITCH;
    }

    public String value() {
        return value;
    }

    /** Chooses a value; false (and no change) if it isn't one of the setting's. */
    public boolean set(String chosen) {
        if (!values.contains(chosen)) {
            return false;
        }
        value = chosen;
        return true;
    }

    /** The value {@code step} places on from this one, around the ends. */
    public void cycle(int step) {
        value = values.get(Math.floorMod(values.indexOf(value) + step, values.size()));
    }

    public void reset() {
        value = defaultValue;
    }

    public boolean changed() {
        return !value.equals(defaultValue);
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean visible() {
        return visible;
    }

    public String description() {
        return description;
    }

    /** Whether this setting's define is on, or has a value, as {@code #ifdef} sees it. */
    boolean defined() {
        return kind == Kind.DEFINE_VALUE || kind == Kind.DEFINE_SWITCH && value.equals("true");
    }

    /** The source line that sets the chosen value, in place of one that declares the setting. */
    String line() {
        return switch (kind) {
            case DEFINE_SWITCH -> (value.equals("true") ? "" : "//") + "#define " + name;
            case DEFINE_VALUE -> "#define " + name + " " + value;
            case CONST_SWITCH, CONST_VALUE -> "const " + type + " " + name + " = " + value + ";";
        };
    }
}
