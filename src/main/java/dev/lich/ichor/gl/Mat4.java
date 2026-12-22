package dev.lich.ichor.gl;

/** 4x4 matrices as OpenGL stores them: 16 floats, column by column. */
public final class Mat4 {
    private Mat4() {
    }

    public static void identity(float[] m) {
        java.util.Arrays.fill(m, 0f);
        m[0] = m[5] = m[10] = m[15] = 1f;
    }

    public static boolean isIdentity(float[] m) {
        for (int i = 0; i < 16; i++) {
            if (m[i] != ((i & 3) == (i >> 2) ? 1f : 0f)) {
                return false;
            }
        }
        return true;
    }

    /** {@code out = a * b}; {@code out} may be {@code a} or {@code b}. */
    public static void multiply(float[] a, float[] b, float[] out) {
        float a00 = a[0], a01 = a[1], a02 = a[2], a03 = a[3];
        float a10 = a[4], a11 = a[5], a12 = a[6], a13 = a[7];
        float a20 = a[8], a21 = a[9], a22 = a[10], a23 = a[11];
        float a30 = a[12], a31 = a[13], a32 = a[14], a33 = a[15];
        for (int column = 0; column < 4; column++) {
            int i = column * 4;
            float b0 = b[i], b1 = b[i + 1], b2 = b[i + 2], b3 = b[i + 3];
            out[i] = a00 * b0 + a10 * b1 + a20 * b2 + a30 * b3;
            out[i + 1] = a01 * b0 + a11 * b1 + a21 * b2 + a31 * b3;
            out[i + 2] = a02 * b0 + a12 * b1 + a22 * b2 + a32 * b3;
            out[i + 3] = a03 * b0 + a13 * b1 + a23 * b2 + a33 * b3;
        }
    }

    public static void translate(float[] m, float x, float y, float z) {
        m[12] += m[0] * x + m[4] * y + m[8] * z;
        m[13] += m[1] * x + m[5] * y + m[9] * z;
        m[14] += m[2] * x + m[6] * y + m[10] * z;
        m[15] += m[3] * x + m[7] * y + m[11] * z;
    }

    public static void scale(float[] m, float x, float y, float z) {
        for (int i = 0; i < 4; i++) {
            m[i] *= x;
            m[4 + i] *= y;
            m[8 + i] *= z;
        }
    }

    /** As glRotatef: {@code angle} in degrees around the axis (x, y, z), which needn't be normalized. */
    public static void rotate(float[] m, float angle, float x, float y, float z, float[] scratch) {
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length == 0f) {
            return;
        }
        x /= length;
        y /= length;
        z /= length;
        double radians = Math.toRadians(angle);
        float c = (float) Math.cos(radians);
        float s = (float) Math.sin(radians);
        float t = 1f - c;
        float[] r = scratch;
        r[0] = x * x * t + c;
        r[1] = y * x * t + z * s;
        r[2] = x * z * t - y * s;
        r[3] = 0f;
        r[4] = x * y * t - z * s;
        r[5] = y * y * t + c;
        r[6] = y * z * t + x * s;
        r[7] = 0f;
        r[8] = x * z * t + y * s;
        r[9] = y * z * t - x * s;
        r[10] = z * z * t + c;
        r[11] = 0f;
        r[12] = 0f;
        r[13] = 0f;
        r[14] = 0f;
        r[15] = 1f;
        multiply(m, r, m);
    }

    public static void ortho(float[] m, double left, double right, double bottom, double top, double near, double far, float[] scratch) {
        float[] o = scratch;
        java.util.Arrays.fill(o, 0f);
        o[0] = (float) (2.0 / (right - left));
        o[5] = (float) (2.0 / (top - bottom));
        o[10] = (float) (-2.0 / (far - near));
        o[12] = (float) (-(right + left) / (right - left));
        o[13] = (float) (-(top + bottom) / (top - bottom));
        o[14] = (float) (-(far + near) / (far - near));
        o[15] = 1f;
        multiply(m, o, m);
    }

    public static void frustum(float[] m, double left, double right, double bottom, double top, double near, double far, float[] scratch) {
        float[] f = scratch;
        java.util.Arrays.fill(f, 0f);
        f[0] = (float) (2.0 * near / (right - left));
        f[5] = (float) (2.0 * near / (top - bottom));
        f[8] = (float) ((right + left) / (right - left));
        f[9] = (float) ((top + bottom) / (top - bottom));
        f[10] = (float) (-(far + near) / (far - near));
        f[11] = -1f;
        f[14] = (float) (-2.0 * far * near / (far - near));
        multiply(m, f, m);
    }

    /** {@code out = (x, y, z, w) * inverse(m)}: how OpenGL moves a plane (or a light direction's row form) into eye space. */
    public static boolean planeTimesInverse(float[] m, float x, float y, float z, float w, float[] out, float[] scratch) {
        if (!invert(m, scratch)) {
            return false;
        }
        float[] i = scratch;
        out[0] = x * i[0] + y * i[1] + z * i[2] + w * i[3];
        out[1] = x * i[4] + y * i[5] + z * i[6] + w * i[7];
        out[2] = x * i[8] + y * i[9] + z * i[10] + w * i[11];
        out[3] = x * i[12] + y * i[13] + z * i[14] + w * i[15];
        return true;
    }

    /** {@code out = m * (x, y, z, w)}. */
    public static void transform(float[] m, float x, float y, float z, float w, float[] out) {
        float ox = m[0] * x + m[4] * y + m[8] * z + m[12] * w;
        float oy = m[1] * x + m[5] * y + m[9] * z + m[13] * w;
        float oz = m[2] * x + m[6] * y + m[10] * z + m[14] * w;
        float ow = m[3] * x + m[7] * y + m[11] * z + m[15] * w;
        out[0] = ox;
        out[1] = oy;
        out[2] = oz;
        out[3] = ow;
    }

    /** Writes the inverse of {@code m} to {@code out} (not {@code m} itself); false if there is none. */
    public static boolean invert(float[] m, float[] out) {
        float[] inv = out;
        inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
        inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
        inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
        inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
        inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
        inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
        inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
        inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
        inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
        inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
        inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
        inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
        inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
        inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
        inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
        inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];
        float det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
        if (det == 0f) {
            return false;
        }
        float scale = 1f / det;
        for (int i = 0; i < 16; i++) {
            inv[i] *= scale;
        }
        return true;
    }
}
