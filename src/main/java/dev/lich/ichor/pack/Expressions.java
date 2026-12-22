package dev.lich.ichor.pack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OptiFine's expression language for custom entity models: numbers, identifiers (model variables {@code part.var} and
 * render parameters, given by a {@link Resolver}), functions, and infix operators merged by precedence from the highest
 * down, left to right within one (|| 2, && 3, == != 7, < <= > >= 8, + - 10, * / % 11); a leading - or ! applies to the
 * term right after it only. Floats and booleans don't mix: an argument of the wrong kind is an error, as is an unknown
 * name.
 */
public final class Expressions {
    private Expressions() {
    }

    /** An expression: a float or a boolean one. */
    public interface Expr {
        boolean bool();

        default float eval() {
            return 0;
        }

        default boolean test() {
            return false;
        }
    }

    /** A float expression. */
    @FunctionalInterface
    public interface FloatExpr extends Expr {
        @Override
        float eval();

        @Override
        default boolean bool() {
            return false;
        }
    }

    /** A number as it's written. */
    private record Constant(float eval) implements FloatExpr {
    }

    /** A boolean expression. */
    @FunctionalInterface
    public interface BoolExpr extends Expr {
        @Override
        boolean test();

        @Override
        default boolean bool() {
            return true;
        }
    }

    /** What names mean, and the game's math the functions use. */
    public interface Resolver {
        /** A variable or parameter by name, or null. */
        Expr resolve(String name);

        /** The game's sin and cos (MathHelper's tables). */
        default float sin(float x) {
            return (float) Math.sin(x);
        }

        default float cos(float x) {
            return (float) Math.cos(x);
        }

        /** The game's atan2 (MathHelper's approximation). */
        default double atan2(double y, double x) {
            return Math.atan2(y, x);
        }

        /** The world's total time % 24000 plus the partial tick, 0 without a world. */
        default float time() {
            return 0;
        }
    }

    public static final class ParseException extends Exception {
        private static final long serialVersionUID = 1L;

        ParseException(String message) {
            super(message);
        }
    }

    private enum Kind { NUMBER, IDENTIFIER, OPERATOR, COMMA, OPEN, CLOSE }

    private record Token(Kind kind, String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    private static final String ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final String DIGITS = "0123456789";

    private static List<Token> tokens(String text) throws ParseException {
        List<Token> list = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            Kind kind;
            String next;
            if (ALPHA.indexOf(c) >= 0) {
                kind = Kind.IDENTIFIER;
                next = ALPHA + DIGITS + "_:.";
            } else if (DIGITS.indexOf(c) >= 0) {
                kind = Kind.NUMBER;
                next = DIGITS + ".";
            } else if ("+-*/%!&|<>=".indexOf(c) >= 0) {
                kind = Kind.OPERATOR;
                next = "&|=";
            } else if (c == ',') {
                kind = Kind.COMMA;
                next = "";
            } else if (c == '(') {
                kind = Kind.OPEN;
                next = "";
            } else if (c == ')') {
                kind = Kind.CLOSE;
                next = "";
            } else {
                throw new ParseException("Invalid character: '" + c + "', in: " + text);
            }
            int start = i++;
            while (i < text.length() && next.indexOf(text.charAt(i)) >= 0) {
                i++;
            }
            list.add(new Token(kind, text.substring(start, i)));
        }
        return list;
    }

    /** A float expression from text. */
    public static FloatExpr parseFloat(String text, Resolver resolver) throws ParseException {
        Expr expr = new Parser(resolver).infix(new ArrayDeque<>(tokens(text)));
        if (expr == null || expr.bool()) {
            throw new ParseException("Not a float expression: " + text);
        }
        return expr::eval;
    }

    /** A boolean expression from text: a shader pack's conditions are in the same language. */
    public static BoolExpr parseBool(String text, Resolver resolver) throws ParseException {
        Expr expr = new Parser(resolver).infix(new ArrayDeque<>(tokens(text)));
        if (expr == null || !expr.bool()) {
            throw new ParseException("Not a boolean expression: " + text);
        }
        return expr::test;
    }

    // ---- Functions.

    /** A function or operator: its name, precedence (0 for none), result kind and parameter kinds. */
    private enum Fn {
        PLUS("+", 10, false), MINUS("-", 10, false), MUL("*", 11, false), DIV("/", 11, false), MOD("%", 11, false), NEG("neg", 12, false),
        PI("pi", 0, false), SIN("sin", 0, false), COS("cos", 0, false), ASIN("asin", 0, false), ACOS("acos", 0, false), TAN("tan", 0, false),
        ATAN("atan", 0, false), ATAN2("atan2", 0, false), TORAD("torad", 0, false), TODEG("todeg", 0, false), MIN("min", 0, false),
        MAX("max", 0, false), CLAMP("clamp", 0, false), ABS("abs", 0, false), FLOOR("floor", 0, false), CEIL("ceil", 0, false),
        EXP("exp", 0, false), FRAC("frac", 0, false), LOG("log", 0, false), POW("pow", 0, false), RANDOM("random", 0, false),
        ROUND("round", 0, false), SIGNUM("signum", 0, false), SQRT("sqrt", 0, false), FMOD("fmod", 0, false), TIME("time", 0, false),
        IF("if", 0, false), NOT("!", 12, true), AND("&&", 3, true), OR("||", 2, true), GREATER(">", 8, true), GREATER_EQUAL(">=", 8, true),
        SMALLER("<", 8, true), SMALLER_EQUAL("<=", 8, true), EQUAL("==", 7, true), NOT_EQUAL("!=", 7, true), BETWEEN("between", 7, true),
        EQUALS("equals", 7, true), IN("in", 0, true), SMOOTH("smooth", 0, false), TRUE("true", 0, true), FALSE("false", 0, true);

        final String name;
        final int precedence;
        final boolean bool;

        Fn(String name, int precedence, boolean bool) {
            this.name = name;
            this.precedence = precedence;
            this.bool = bool;
        }

        static Fn parse(String name) {
            for (Fn f : values()) {
                if (f.name.equals(name)) {
                    return f;
                }
            }
            return null;
        }

        /** The parameter kinds (true for boolean) for {@code count} arguments, or null if that count is wrong. */
        boolean[] params(int count) {
            return switch (this) {
                case PI, RANDOM, TIME, TRUE, FALSE -> count == 0 ? new boolean[0] : null;
                case NEG, SIN, COS, ASIN, ACOS, TAN, ATAN, TORAD, TODEG, ABS, FLOOR, CEIL, EXP, FRAC, LOG, ROUND, SIGNUM, SQRT ->
                        floats(count, 1);
                case NOT -> count == 1 ? new boolean[]{true} : null;
                case AND, OR -> count == 2 ? new boolean[]{true, true} : null;
                case PLUS, MINUS, MUL, DIV, MOD, ATAN2, POW, FMOD, GREATER, GREATER_EQUAL, SMALLER, SMALLER_EQUAL, EQUAL, NOT_EQUAL ->
                        floats(count, 2);
                case CLAMP, BETWEEN, EQUALS -> floats(count, 3);
                case MIN, MAX -> count >= 1 ? new boolean[count] : null;
                case IN -> count >= 2 ? new boolean[count] : null;
                case SMOOTH -> count >= 1 && count <= 4 ? new boolean[count] : null;
                case IF -> {
                    if (count < 3 || count % 2 == 0) {
                        yield null;
                    }
                    boolean[] kinds = new boolean[count];
                    for (int i = 0; i < count - 1; i += 2) {
                        kinds[i] = true;
                    }
                    yield kinds;
                }
            };
        }

        private static boolean[] floats(int count, int wanted) {
            return count == wanted ? new boolean[count] : null;
        }

        /** The number of parameters it takes with none given (0 for constants). */
        boolean takesNone() {
            return params(0) != null;
        }
    }

    private static final Map<Integer, float[]> SMOOTH = new HashMap<>();
    /** The ids of smooth() calls without one, far from any a pack would give. */
    private static int nextSmooth = 1 << 24;

    /** The {@code smooth} function: the value eases towards the target over the fade time (seconds), per id. */
    private static float smooth(int id, float value, float fadeUp, float fadeDown) {
        synchronized (SMOOTH) {
            long now = System.currentTimeMillis();
            float[] state = SMOOTH.get(id);
            if (state == null) {
                state = new float[]{value, 0, 0};
                SMOOTH.put(id, state);
                setTime(state, now);
            }
            float previous = state[0];
            float dt = (float) (now - time(state)) / 1000.0F;
            float fade = value >= previous ? fadeUp : fadeDown;
            float result;
            if (dt <= 0) {
                result = previous;
            } else {
                float delta = value - previous;
                if (fade > 0 && dt < fade && Math.abs(delta) > 1.0E-6F) {
                    float updates = fade / dt;
                    float k = 4.61F - 1.0F / (0.13F + updates / 10.0F);
                    float t = Math.max(0, Math.min(1, dt / fade * k));
                    result = previous + delta * t;
                } else {
                    result = value;
                }
            }
            state[0] = result;
            setTime(state, now);
            return result;
        }
    }

    private static long time(float[] state) {
        return ((long) Float.floatToRawIntBits(state[1]) << 32) | (Float.floatToRawIntBits(state[2]) & 0xFFFFFFFFL);
    }

    private static void setTime(float[] state, long time) {
        state[1] = Float.intBitsToFloat((int) (time >>> 32));
        state[2] = Float.intBitsToFloat((int) time);
    }

    private static Expr make(Fn fn, Expr[] given, Resolver r) throws ParseException {
        Expr[] a = given;
        if (fn == Fn.SMOOTH && a.length > 0 && a.length < 4 && !(a[0] instanceof Constant)) {
            // The id is optional: one of its own, then.
            a = new Expr[given.length + 1];
            a[0] = new Constant(nextSmooth++);
            System.arraycopy(given, 0, a, 1, given.length);
        }
        return makeChecked(fn, a, r);
    }

    private static Expr makeChecked(Fn fn, Expr[] a, Resolver r) throws ParseException {
        boolean[] kinds = fn.params(a.length);
        if (kinds == null) {
            throw new ParseException("Invalid number of arguments, function: \"" + fn.name + "\", count arguments: " + a.length);
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i].bool() != kinds[i]) {
                throw new ParseException("Invalid argument type, function: \"" + fn.name + "\", index: " + i);
            }
        }
        return switch (fn) {
            case PLUS -> (FloatExpr) () -> a[0].eval() + a[1].eval();
            case MINUS -> (FloatExpr) () -> a[0].eval() - a[1].eval();
            case MUL -> (FloatExpr) () -> a[0].eval() * a[1].eval();
            case DIV -> (FloatExpr) () -> a[0].eval() / a[1].eval();
            case MOD -> (FloatExpr) () -> {
                float x = a[0].eval();
                float y = a[1].eval();
                return x - y * (float) ((int) (x / y));
            };
            case NEG -> (FloatExpr) () -> -a[0].eval();
            case PI -> (FloatExpr) () -> (float) Math.PI;
            case SIN -> (FloatExpr) () -> r.sin(a[0].eval());
            case COS -> (FloatExpr) () -> r.cos(a[0].eval());
            case ASIN -> (FloatExpr) () -> (float) Math.asin(a[0].eval());
            case ACOS -> (FloatExpr) () -> (float) Math.acos(a[0].eval());
            case TAN -> (FloatExpr) () -> (float) Math.tan(a[0].eval());
            case ATAN -> (FloatExpr) () -> (float) Math.atan(a[0].eval());
            case ATAN2 -> (FloatExpr) () -> (float) r.atan2(a[0].eval(), a[1].eval());
            case TORAD -> (FloatExpr) () -> a[0].eval() / 180.0F * (float) Math.PI;
            case TODEG -> (FloatExpr) () -> a[0].eval() / (float) Math.PI * 180.0F;
            case MIN -> (FloatExpr) () -> {
                float m = a[0].eval();
                for (int i = 1; i < a.length; i++) {
                    m = Math.min(m, a[i].eval());
                }
                return m;
            };
            case MAX -> (FloatExpr) () -> {
                float m = a[0].eval();
                for (int i = 1; i < a.length; i++) {
                    m = Math.max(m, a[i].eval());
                }
                return m;
            };
            case CLAMP -> (FloatExpr) () -> {
                float v = a[0].eval();
                float lo = a[1].eval();
                float hi = a[2].eval();
                return v < lo ? lo : v > hi ? hi : v;
            };
            case ABS -> (FloatExpr) () -> {
                float v = a[0].eval();
                return v >= 0.0F ? v : -v;
            };
            case FLOOR -> (FloatExpr) () -> {
                float v = a[0].eval();
                int i = (int) v;
                return v < (float) i ? i - 1 : i;
            };
            case CEIL -> (FloatExpr) () -> {
                float v = a[0].eval();
                int i = (int) v;
                return v > (float) i ? i + 1 : i;
            };
            case EXP -> (FloatExpr) () -> (float) Math.exp(a[0].eval());
            case FRAC -> (FloatExpr) () -> {
                double v = a[0].eval();
                long f = (long) v;
                return (float) (v - (v < (double) f ? f - 1L : f));
            };
            case LOG -> (FloatExpr) () -> (float) Math.log(a[0].eval());
            case POW -> (FloatExpr) () -> (float) Math.pow(a[0].eval(), a[1].eval());
            case RANDOM -> (FloatExpr) () -> (float) Math.random();
            case ROUND -> (FloatExpr) () -> (float) Math.round(a[0].eval());
            case SIGNUM -> (FloatExpr) () -> Math.signum(a[0].eval());
            case SQRT -> (FloatExpr) () -> (float) Math.sqrt(a[0].eval());
            case FMOD -> (FloatExpr) () -> {
                float x = a[0].eval();
                float y = a[1].eval();
                double q = x / y;
                int i = (int) q;
                return x - y * (float) (q < (double) i ? i - 1 : i);
            };
            case TIME -> (FloatExpr) r::time;
            case IF -> (FloatExpr) () -> {
                int checks = (a.length - 1) / 2;
                for (int i = 0; i < checks; i++) {
                    if (a[i * 2].test()) {
                        return a[i * 2 + 1].eval();
                    }
                }
                return a[checks * 2].eval();
            };
            case SMOOTH -> (FloatExpr) () -> {
                int id = (int) a[0].eval();
                float value = a.length > 1 ? a[1].eval() : 0;
                float up = a.length > 2 ? a[2].eval() : 1.0F;
                float down = a.length > 3 ? a[3].eval() : up;
                return smooth(id, value, up, down);
            };
            case NOT -> (BoolExpr) () -> !a[0].test();
            case AND -> (BoolExpr) () -> a[0].test() && a[1].test();
            case OR -> (BoolExpr) () -> a[0].test() || a[1].test();
            case GREATER -> (BoolExpr) () -> a[0].eval() > a[1].eval();
            case GREATER_EQUAL -> (BoolExpr) () -> a[0].eval() >= a[1].eval();
            case SMALLER -> (BoolExpr) () -> a[0].eval() < a[1].eval();
            case SMALLER_EQUAL -> (BoolExpr) () -> a[0].eval() <= a[1].eval();
            case EQUAL -> (BoolExpr) () -> a[0].eval() == a[1].eval();
            case NOT_EQUAL -> (BoolExpr) () -> a[0].eval() != a[1].eval();
            case BETWEEN -> (BoolExpr) () -> {
                float v = a[0].eval();
                return v >= a[1].eval() && v <= a[2].eval();
            };
            case EQUALS -> (BoolExpr) () -> Math.abs(a[0].eval() - a[1].eval()) <= a[2].eval();
            case IN -> (BoolExpr) () -> {
                float v = a[0].eval();
                for (int i = 1; i < a.length; i++) {
                    if (v == a[i].eval()) {
                        return true;
                    }
                }
                return false;
            };
            case TRUE -> (BoolExpr) () -> true;
            case FALSE -> (BoolExpr) () -> false;
        };
    }

    // ---- Parsing.

    private static final class Parser {
        private final Resolver resolver;

        Parser(Resolver resolver) {
            this.resolver = resolver;
        }

        Expr infix(Deque<Token> deque) throws ParseException {
            if (deque.isEmpty()) {
                return null;
            }
            List<Expr> exprs = new ArrayList<>();
            List<Fn> ops = new ArrayList<>();
            exprs.add(term(deque));
            while (true) {
                Token op = deque.poll();
                if (op == null) {
                    break;
                }
                if (op.kind != Kind.OPERATOR) {
                    throw new ParseException("Invalid operator: " + op);
                }
                Fn fn = Fn.parse(op.text);
                Expr next = term(deque);
                if (fn == null) {
                    throw new ParseException("Invalid operator: " + op);
                }
                ops.add(fn);
                exprs.add(next);
            }
            if (exprs.size() == 1) {
                return exprs.getFirst();
            }
            int min = Integer.MAX_VALUE;
            int max = Integer.MIN_VALUE;
            for (Fn fn : ops) {
                min = Math.min(min, fn.precedence);
                max = Math.max(max, fn.precedence);
            }
            if (max < min || max - min > 10) {
                throw new ParseException("Invalid infix precedence, min: " + min + ", max: " + max);
            }
            for (int p = max; p >= min; p--) {
                for (int i = 0; i < ops.size(); i++) {
                    Fn fn = ops.get(i);
                    if (fn.precedence == p) {
                        ops.remove(i);
                        Expr a = exprs.remove(i);
                        Expr b = exprs.remove(i);
                        exprs.add(i, make(fn, new Expr[]{a, b}, resolver));
                        i--;
                    }
                }
            }
            if (exprs.size() != 1 || !ops.isEmpty()) {
                throw new ParseException("Error merging operators");
            }
            return exprs.getFirst();
        }

        private Expr term(Deque<Token> deque) throws ParseException {
            Token token = deque.poll();
            if (token == null) {
                throw new ParseException("Missing expression");
            }
            switch (token.kind) {
                case NUMBER -> {
                    try {
                        return new Constant(Float.parseFloat(token.text));
                    } catch (NumberFormatException e) {
                        throw new ParseException("Invalid float value: " + token);
                    }
                }
                case IDENTIFIER -> {
                    Token next = deque.peek();
                    Fn fn = Fn.parse(token.text);
                    if (next != null && next.kind == Kind.OPEN) {
                        if (fn == null) {
                            throw new ParseException("Unknown function: " + token);
                        }
                    } else if (fn != null && !fn.takesNone()) {
                        throw new ParseException("Missing arguments: " + token);
                    }
                    if (fn != null) {
                        return function(fn, deque);
                    }
                    Expr variable = resolver.resolve(token.text);
                    if (variable == null) {
                        throw new ParseException("Model variable not found: " + token);
                    }
                    return variable;
                }
                case OPEN -> {
                    return infix(group(deque, Kind.CLOSE, true));
                }
                case OPERATOR -> {
                    if (token.text.equals("+")) {
                        return term(deque);
                    }
                    if (token.text.equals("-")) {
                        return make(Fn.NEG, new Expr[]{term(deque)}, resolver);
                    }
                    if (token.text.equals("!")) {
                        return make(Fn.NOT, new Expr[]{term(deque)}, resolver);
                    }
                    throw new ParseException("Invalid expression: " + token);
                }
                default -> throw new ParseException("Invalid expression: " + token);
            }
        }

        private Expr function(Fn fn, Deque<Token> deque) throws ParseException {
            if (fn.takesNone()) {
                Token open = deque.peek();
                if (open == null || open.kind != Kind.OPEN) {
                    return make(fn, new Expr[0], resolver);
                }
            }
            deque.poll();
            Deque<Token> inside = group(deque, Kind.CLOSE, true);
            List<Expr> args = new ArrayList<>();
            while (true) {
                Expr arg = infix(group(inside, Kind.COMMA, false));
                if (arg == null) {
                    break;
                }
                args.add(arg);
            }
            return make(fn, args.toArray(new Expr[0]), resolver);
        }

        private static Deque<Token> group(Deque<Token> deque, Kind end, boolean required) throws ParseException {
            Deque<Token> group = new ArrayDeque<>();
            int level = 0;
            while (!deque.isEmpty()) {
                Token token = deque.poll();
                if (level == 0 && token.kind == end) {
                    return group;
                }
                group.add(token);
                if (token.kind == Kind.OPEN) {
                    level++;
                } else if (token.kind == Kind.CLOSE) {
                    level--;
                }
            }
            if (required) {
                throw new ParseException("Missing end token: " + end);
            }
            return group;
        }
    }
}
