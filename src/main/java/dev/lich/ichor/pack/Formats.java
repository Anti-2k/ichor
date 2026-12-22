package dev.lich.ichor.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.StringTokenizer;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * What OptiFine's resource-pack formats share: paths relative to a properties file, int lists and range lists, name
 * matchers, booleans, the position hash, properties read in file order. Names no game class, so both versions and the
 * builder threads use it.
 */
public final class Formats {
    private static final Logger LOG = LogManager.getLogger("Ichor");

    /** The 256 characters of the game's ASCII font page, in its order (the same string in 1.7.10 and 1.8.9). */
    public static final String ASCII = "\u00c0\u00c1\u00c2\u00c8\u00ca\u00cb\u00cd\u00d3\u00d4\u00d5\u00da\u00df\u00e3\u00f5\u011f\u0130\u0131\u0152\u0153\u015e\u015f\u0174\u0175\u017e\u0207\u0000\u0000\u0000\u0000\u0000\u0000\u0000 !\"#$%&\'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~\u0000\u00c7\u00fc\u00e9\u00e2\u00e4\u00e0\u00e5\u00e7\u00ea\u00eb\u00e8\u00ef\u00ee\u00ec\u00c4\u00c5\u00c9\u00e6\u00c6\u00f4\u00f6\u00f2\u00fb\u00f9\u00ff\u00d6\u00dc\u00f8\u00a3\u00d8\u00d7\u0192\u00e1\u00ed\u00f3\u00fa\u00f1\u00d1\u00aa\u00ba\u00bf\u00ae\u00ac\u00bd\u00bc\u00a1\u00ab\u00bb\u2591\u2592\u2593\u2502\u2524\u2561\u2562\u2556\u2555\u2563\u2551\u2557\u255d\u255c\u255b\u2510\u2514\u2534\u252c\u251c\u2500\u253c\u255e\u255f\u255a\u2554\u2569\u2566\u2560\u2550\u256c\u2567\u2568\u2564\u2565\u2559\u2558\u2552\u2553\u256b\u256a\u2518\u250c\u2588\u2584\u258c\u2590\u2580\u03b1\u03b2\u0393\u03c0\u03a3\u03c3\u03bc\u03c4\u03a6\u0398\u03a9\u03b4\u221e\u2205\u2208\u2229\u2261\u00b1\u2265\u2264\u2320\u2321\u00f7\u2248\u00b0\u2219\u00b7\u221a\u207f\u00b2\u25a0\u0000";

    private Formats() {
    }

    /** A pack's file, as OptiFine's formats read them. */
    public interface Files {
        /** A file's contents (a path within assets/minecraft), from the top pack that has it, or null. */
        InputStream open(String path);

        /** Whether some pack, or the game, has this file. */
        boolean has(String path);

        /** The enabled packs' files, to list folders. */
        PackFiles files();
    }

    /** {@code java.util.Properties} that also keeps its keys in the file's order. */
    public static final class OrderedProperties extends Properties {
        private static final long serialVersionUID = 1L;
        private final transient List<String> order = new ArrayList<>();

        @Override
        public synchronized Object put(Object key, Object value) {
            if (!containsKey(key)) {
                order.add((String) key);
            }
            return super.put(key, value);
        }

        /** The keys in the order the file has them. */
        public List<String> orderedKeys() {
            return Collections.unmodifiableList(order);
        }
    }

    /** A properties file from the top pack that has it, or null (missing or unreadable, with a warning for the latter). */
    public static OrderedProperties properties(Files files, String path) {
        InputStream in = files.open(path);
        if (in == null) {
            return null;
        }
        try (in) {
            OrderedProperties props = new OrderedProperties();
            props.load(in);
            return props;
        } catch (IOException | RuntimeException e) {
            LOG.warn("Ichor: can't read {}: {}", path, e.toString());
            return null;
        }
    }

    /** A path in a pack's file: {@code ./x} beside the properties file, {@code ~/x} in mcpatcher. */
    public static String fixPath(String path, String basePath) {
        if (path.startsWith("assets/minecraft/")) {
            return path.substring("assets/minecraft/".length());
        }
        if (path.startsWith("./")) {
            return basePath + "/" + path.substring(2);
        }
        if (path.startsWith("/~")) {
            path = path.substring(1);
        }
        if (path.startsWith("~/")) {
            return "mcpatcher/" + path.substring(2);
        }
        if (path.startsWith("/")) {
            return "mcpatcher/" + path.substring(1);
        }
        return path;
    }

    /** The folder a file is in, without the last slash ("" for none). */
    public static String folder(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    /** A file's name without its folder and its last extension. */
    public static String baseName(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    /** Integer.parseInt of the trimmed value, or {@code fallback}. */
    public static int parseInt(String value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Float.parseFloat of the trimmed value, or {@code fallback}. */
    public static float parseFloat(String value, float fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Float.parseFloat(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** "true" or "false" (any case), else null with a warning naming {@code what}. */
    public static Boolean parseBoolean(String value, String what) {
        if (value == null) {
            return null;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.equals("true")) {
            return Boolean.TRUE;
        }
        if (v.equals("false")) {
            return Boolean.FALSE;
        }
        LOG.warn("Ichor: {}: {} isn't true or false", what, value);
        return null;
    }

    /**
     * A list of numbers: numbers and ranges {@code a-b} (expanded), split on spaces and commas; bad entries are left
     * out with a warning.
     */
    public static int[] intList(String value, String what) {
        if (value == null) {
            return null;
        }
        List<Integer> list = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ,");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken();
            int dash = token.indexOf('-');
            if (dash >= 0) {
                String[] parts = token.split("-");
                int a = parts.length == 2 ? parseInt(parts[0], -1) : -1;
                int b = parts.length == 2 ? parseInt(parts[1], -1) : -1;
                if (a < 0 || b < 0 || a > b) {
                    LOG.warn("Ichor: {}: bad range {}", what, token);
                    continue;
                }
                for (int i = a; i <= b; i++) {
                    list.add(i);
                }
            } else {
                int n = parseInt(token, -1);
                if (n < 0) {
                    LOG.warn("Ichor: {}: bad number {}", what, token);
                    continue;
                }
                list.add(n);
            }
        }
        int[] result = new int[list.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = list.get(i);
        }
        return result;
    }

    /**
     * A range list, as pairs {@code [min, max]}: {@code n}, {@code a-b}; any bad entry makes the whole list null, which
     * is no condition.
     */
    public static int[][] rangeList(String value, String what) {
        if (value == null) {
            return null;
        }
        List<int[]> ranges = new ArrayList<>();
        StringTokenizer tokens = new StringTokenizer(value, " ,");
        while (tokens.hasMoreTokens()) {
            String token = tokens.nextToken().trim();
            int dash = token.indexOf('-');
            int[] range;
            if (dash >= 0) {
                int a = parseInt(token.substring(0, dash), -1);
                int b = parseInt(token.substring(dash + 1), -1);
                range = a < 0 || b < 0 ? null : new int[]{Math.min(a, b), Math.max(a, b)};
            } else {
                int n = parseInt(token, -1);
                range = n < 0 ? null : new int[]{n, n};
            }
            if (range == null) {
                LOG.warn("Ichor: {}: bad range list {}", what, value);
                return null;
            }
            ranges.add(range);
        }
        return ranges.toArray(new int[0][]);
    }

    /** Whether {@code value} is in one of the ranges (null ranges: always). */
    public static boolean inRanges(int[][] ranges, int value) {
        if (ranges == null) {
            return true;
        }
        for (int[] range : ranges) {
            if (value >= range[0] && value <= range[1]) {
                return true;
            }
        }
        return false;
    }

    /** Mixes an integer's bits: the hash the position-dependent choices use. */
    public static int intHash(int x) {
        x = x ^ 61 ^ x >> 16;
        x += x << 3;
        x ^= x >> 4;
        x *= 668265261;
        x ^= x >> 15;
        return x;
    }

    /** A position's random number, the same every time: x, then z, then y. */
    public static int random(int x, int y, int z, int face) {
        int r = intHash(face + 37);
        r = intHash(r + x);
        r = intHash(r + z);
        r = intHash(r + y);
        return r & Integer.MAX_VALUE;
    }

    /**
     * A name condition: exact, {@code pattern:} (with {@code *} and {@code ?}), {@code ipattern:}, {@code regex:},
     * {@code iregex:}. A leading {@code !} is dropped and ignored.
     */
    public static final class NameMatch {
        private static final int EXACT = 0;
        private static final int PATTERN = 1;
        private static final int IPATTERN = 2;
        private static final int REGEX = 3;
        private static final int IREGEX = 4;

        private final int kind;
        private final String value;
        private final Pattern regex;

        private NameMatch(int kind, String value, Pattern regex) {
            this.kind = kind;
            this.value = value;
            this.regex = regex;
        }

        /** The matcher of a value, or null if it can't be read (a bad regular expression). */
        public static NameMatch parse(String text) {
            if (text == null) {
                return null;
            }
            String v = text;
            if (v.startsWith("!")) {
                v = v.substring(1);
            }
            int kind = EXACT;
            if (v.startsWith("pattern:")) {
                kind = PATTERN;
                v = v.substring("pattern:".length());
            } else if (v.startsWith("ipattern:")) {
                kind = IPATTERN;
                v = v.substring("ipattern:".length()).toLowerCase(Locale.ROOT);
            } else if (v.startsWith("regex:")) {
                kind = REGEX;
                v = v.substring("regex:".length());
            } else if (v.startsWith("iregex:")) {
                kind = IREGEX;
                v = v.substring("iregex:".length()).toLowerCase(Locale.ROOT);
            }
            v = unescapeJava(v);
            Pattern regex = null;
            if (kind == REGEX || kind == IREGEX) {
                try {
                    regex = Pattern.compile(v);
                } catch (PatternSyntaxException e) {
                    LOG.warn("Ichor: bad regular expression {}", v);
                    return null;
                }
            }
            return new NameMatch(kind, v, regex);
        }

        public boolean matches(String name) {
            if (name == null) {
                return false;
            }
            return switch (kind) {
                case PATTERN -> wildcard(name, value);
                case IPATTERN -> wildcard(name.toLowerCase(Locale.ROOT), value);
                case REGEX -> regex.matcher(name).matches();
                case IREGEX -> regex.matcher(name.toLowerCase(Locale.ROOT)).matches();
                default -> name.equals(value);
            };
        }

        /** {@code *} any run of characters, {@code ?} one. */
        private static boolean wildcard(String s, String mask) {
            return wildcard(s, 0, mask, 0);
        }

        private static boolean wildcard(String s, int si, String mask, int mi) {
            while (mi < mask.length()) {
                char m = mask.charAt(mi);
                if (m == '*') {
                    for (int i = si; i <= s.length(); i++) {
                        if (wildcard(s, i, mask, mi + 1)) {
                            return true;
                        }
                    }
                    return false;
                }
                if (si >= s.length() || m != '?' && m != s.charAt(si)) {
                    return false;
                }
                si++;
                mi++;
            }
            return si == s.length();
        }
    }

    /** Commons Lang's {@code StringEscapeUtils.unescapeJava}, for what name values need. */
    public static String unescapeJava(String s) {
        if (s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                out.append(c);
                continue;
            }
            char n = s.charAt(++i);
            switch (n) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'r' -> out.append('\r');
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'u' -> {
                    if (i + 4 < s.length()) {
                        try {
                            out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                            i += 4;
                            break;
                        } catch (NumberFormatException e) {
                            // kept as written
                        }
                    }
                    out.append('\\').append(n);
                }
                default -> out.append(n);
            }
        }
        return out.toString();
    }
}
