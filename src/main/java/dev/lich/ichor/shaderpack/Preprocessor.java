package dev.lich.ichor.shaderpack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Follows a file's preprocessor lines to tell which of its lines are in effect: for the directives packs give the mod
 * in their shaders' comments and constants ({@link ShaderDirectives}), and for {@code shaders.properties}, which may use
 * the preprocessor too. The shaders' code itself is preprocessed by the compiler, but for conditions whose macros paste
 * tokens ({@code ##}), which it doesn't take and drivers do ({@link #pasted}).
 */
final class Preprocessor {
    private static final Pattern DIRECTIVE = Pattern.compile("^\\s*#\\s*(define|undef|ifdef|ifndef|if|elif|else|endif)\\b(.*)$");
    private static final Pattern NAME = Pattern.compile("^([A-Za-z_]\\w*)(.*)$");

    /** One open #if: whether the lines around it count, whether its branch does, and whether one of its branches did. */
    private static final class Branch {
        final boolean outer;
        boolean active;
        boolean taken;

        Branch(boolean outer, boolean active) {
            this.outer = outer;
            this.active = active;
            this.taken = active;
        }
    }

    /** A macro with parameters. */
    private record Function(List<String> parameters, String body) {
    }

    private static final Pattern CALL = Pattern.compile("^\\(([^)]*)\\)(.*)$");
    private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");

    private final Map<String, String> macros = new HashMap<>();
    private final Map<String, Function> functions = new HashMap<>();
    private final Deque<Branch> branches = new ArrayDeque<>();

    void define(String name, String value) {
        macros.put(name, value);
    }

    private boolean active() {
        return branches.isEmpty() || branches.peek().outer && branches.peek().active;
    }

    static boolean isDirective(String line) {
        return line.indexOf('#') >= 0 && DIRECTIVE.matcher(line).matches();
    }

    /** Takes the next line; true if it's in effect and not itself one of the preprocessor's. */
    boolean line(String line) {
        Matcher m = line.indexOf('#') < 0 ? null : DIRECTIVE.matcher(line);
        if (m == null || !m.matches()) {
            return active();
        }
        String rest = m.group(2);
        int comment = rest.indexOf("//");
        if (comment >= 0) {
            rest = rest.substring(0, comment);
        }
        rest = rest.replaceAll("/\\*.*?\\*/", " ").trim();
        switch (m.group(1)) {
            case "define" -> {
                Matcher name = NAME.matcher(rest);
                if (active() && name.matches()) {
                    Matcher call = CALL.matcher(name.group(2));
                    functions.remove(name.group(1));
                    if (call.matches()) {
                        functions.put(name.group(1), new Function(Arrays.stream(call.group(1).split(",")).map(String::trim).toList(), call.group(2).trim()));
                    }
                    macros.put(name.group(1), call.matches() ? "" : name.group(2).trim());
                }
            }
            case "undef" -> {
                if (active()) {
                    macros.remove(rest);
                    functions.remove(rest);
                }
            }
            case "ifdef" -> branches.push(new Branch(active(), macros.containsKey(rest)));
            case "ifndef" -> branches.push(new Branch(active(), !macros.containsKey(rest)));
            // A condition in a part that's left out isn't looked at: it may use what only that part defines.
            case "if" -> branches.push(new Branch(active(), active() && evaluate(rest)));
            case "elif" -> {
                Branch b = branches.peek();
                if (b != null) {
                    b.active = b.outer && !b.taken && evaluate(rest);
                    b.taken |= b.active;
                }
            }
            case "else" -> {
                Branch b = branches.peek();
                if (b != null) {
                    b.active = !b.taken;
                    b.taken = true;
                }
            }
            default -> branches.poll();
        }
        return false;
    }

    /** A source with the conditions that paste tokens together replaced by their values, its lines kept. */
    static String pasted(String source) {
        if (!source.contains("##")) {
            return source;
        }
        Preprocessor p = new Preprocessor();
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            Matcher m = line.indexOf('#') < 0 ? null : DIRECTIVE.matcher(line);
            boolean condition = m != null && m.matches() && m.group(1).endsWith("if") && p.pastes(m.group(2), new HashSet<>());
            p.line(line);
            if (condition) {
                // Whether an earlier branch was taken is left to the compiler: this one's value is asked for only if none was.
                line = "#" + m.group(1) + (p.branches.peek() != null && p.branches.peek().active ? " 1" : " 0");
            }
            out.append(line).append('\n');
        }
        out.setLength(out.length() - 1);
        return out.toString();
    }

    /** Whether a text's macros, or those they come to, paste tokens. */
    private boolean pastes(String text, Set<String> seen) {
        Matcher words = WORD.matcher(text);
        while (words.find()) {
            String word = words.group();
            if (macros.containsKey(word) && seen.add(word)) {
                Function f = functions.get(word);
                String body = f == null ? macros.get(word) : f.body;
                if (body.contains("##") || pastes(body, seen)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A macro's body for a call's arguments: expanded first, as in C, but where they are pasted to what's beside them. */
    private String call(Function f, List<String> arguments, Set<String> expanding) {
        StringBuilder out = new StringBuilder();
        Matcher words = WORD.matcher(f.body);
        int at = 0;
        while (words.find()) {
            int parameter = f.parameters.indexOf(words.group());
            if (parameter < 0 || parameter >= arguments.size()) {
                continue;
            }
            boolean pasted = f.body.substring(0, words.start()).stripTrailing().endsWith("##")
                    || f.body.substring(words.end()).stripLeading().startsWith("##");
            String argument = arguments.get(parameter).trim();
            out.append(f.body, at, words.start()).append(pasted ? argument : expand(argument, expanding));
            at = words.end();
        }
        return out.append(f.body.substring(at)).toString().replaceAll("\\s*##\\s*", "");
    }

    /** A text with its macros without parameters replaced, all the way down. */
    private String expand(String text, Set<String> expanding) {
        StringBuilder out = new StringBuilder();
        Matcher words = WORD.matcher(text);
        int at = 0;
        while (words.find()) {
            String word = words.group();
            String value = functions.containsKey(word) || expanding.contains(word) ? null : macros.get(word);
            if (value != null) {
                Set<String> inner = new HashSet<>(expanding);
                inner.add(word);
                out.append(text, at, words.start()).append(expand(value, inner));
                at = words.end();
            }
        }
        return out.append(text.substring(at)).toString();
    }

    /** A condition's value; one that can't be read is false, as OptiFine has it. */
    boolean evaluate(String condition) {
        try {
            Expression e = new Expression(condition, new HashSet<>());
            double value = e.or();
            e.end();
            return value != 0;
        } catch (IllegalArgumentException | StringIndexOutOfBoundsException e) {
            return false;
        }
    }

    /** C's constant expressions, on doubles: packs compare their settings' decimal values too, as OptiFine lets them. */
    private final class Expression {
        private final String s;
        /** The macros being expanded, so one that names itself ends. */
        private final Set<String> expanding;
        private int at;

        Expression(String s, Set<String> expanding) {
            this.s = s;
            this.expanding = expanding;
        }

        private void space() {
            while (at < s.length() && Character.isWhitespace(s.charAt(at))) {
                at++;
            }
        }

        private boolean take(String operator) {
            space();
            if (!s.startsWith(operator, at)) {
                return false;
            }
            at += operator.length();
            return true;
        }

        void end() {
            space();
            if (at < s.length()) {
                throw new IllegalArgumentException(s);
            }
        }

        double or() {
            double v = and();
            while (take("||")) {
                double w = and();
                v = v != 0 || w != 0 ? 1 : 0;
            }
            return v;
        }

        private double and() {
            double v = equal();
            while (take("&&")) {
                double w = equal();
                v = v != 0 && w != 0 ? 1 : 0;
            }
            return v;
        }

        private double equal() {
            double v = compare();
            while (true) {
                if (take("==")) {
                    v = v == compare() ? 1 : 0;
                } else if (take("!=")) {
                    v = v != compare() ? 1 : 0;
                } else {
                    return v;
                }
            }
        }

        private double compare() {
            double v = sum();
            while (true) {
                if (take("<=")) {
                    v = v <= sum() ? 1 : 0;
                } else if (take(">=")) {
                    v = v >= sum() ? 1 : 0;
                } else if (take("<")) {
                    v = v < sum() ? 1 : 0;
                } else if (take(">")) {
                    v = v > sum() ? 1 : 0;
                } else {
                    return v;
                }
            }
        }

        private double sum() {
            double v = product();
            while (true) {
                if (take("+")) {
                    v += product();
                } else if (take("-")) {
                    v -= product();
                } else {
                    return v;
                }
            }
        }

        private double product() {
            double v = unary();
            while (true) {
                if (take("*")) {
                    v *= unary();
                } else if (take("/")) {
                    double w = unary();
                    // Whole numbers divide as C's do.
                    v = v == Math.rint(v) && w == Math.rint(w) && w != 0 ? (double) ((long) v / (long) w) : v / w;
                } else if (take("%")) {
                    v %= unary();
                } else {
                    return v;
                }
            }
        }

        private double unary() {
            if (take("!")) {
                return unary() == 0 ? 1 : 0;
            }
            if (take("-")) {
                return -unary();
            }
            if (take("+")) {
                return unary();
            }
            if (take("(")) {
                double v = or();
                if (!take(")")) {
                    throw new IllegalArgumentException(s);
                }
                return v;
            }
            space();
            int start = at;
            while (at < s.length() && (Character.isLetterOrDigit(s.charAt(at)) || s.charAt(at) == '_' || s.charAt(at) == '.')) {
                at++;
            }
            if (start == at) {
                throw new IllegalArgumentException(s);
            }
            String word = s.substring(start, at);
            if (Character.isDigit(word.charAt(0)) || word.charAt(0) == '.') {
                if (word.startsWith("0x") || word.startsWith("0X")) {
                    return Long.decode(word);
                }
                return Double.parseDouble(word.replaceAll("[uUlLfF]+$", ""));
            }
            if (word.equals("defined")) {
                boolean paren = take("(");
                space();
                int from = at;
                while (at < s.length() && (Character.isLetterOrDigit(s.charAt(at)) || s.charAt(at) == '_')) {
                    at++;
                }
                String name = s.substring(from, at);
                if (name.isEmpty() || paren && !take(")")) {
                    throw new IllegalArgumentException(s);
                }
                return macros.containsKey(name) ? 1 : 0;
            }
            if (word.equals("true")) {
                return 1;
            }
            String value = macros.get(word);
            Function function = expanding.contains(word) ? null : functions.get(word);
            if (function != null && take("(")) {
                List<String> arguments = new ArrayList<>();
                int depth = 0;
                int from = at;
                for (; ; at++) {
                    char c = s.charAt(at);
                    if (depth == 0 && (c == ',' || c == ')')) {
                        arguments.add(s.substring(from, at));
                        from = at + 1;
                        if (c == ')') {
                            at++;
                            break;
                        }
                    }
                    depth += c == '(' ? 1 : c == ')' ? -1 : 0;
                }
                value = call(function, arguments, expanding);
            }
            // As in C, a name that isn't defined is 0; a switch (defined as nothing) counts as on.
            if (value == null || expanding.contains(word)) {
                return 0;
            }
            if (value.isEmpty()) {
                return 1;
            }
            Set<String> inner = new HashSet<>(expanding);
            inner.add(word);
            Expression e = new Expression(value, inner);
            double v = e.or();
            e.end();
            return v;
        }
    }
}
