package dev.lich.ichor.gl;

import org.lwjgl.system.MemoryUtil;

/**
 * Quads drawn later in one draw: each is kept as the current modelview, color, normal and lightmap coordinate would
 * draw it now, its corners and normal in the camera's space, at the first one's scale: without GL_NORMALIZE, how a
 * matrix scales changes how bright normals are lit. For things of one kind the game draws one by one, each with a
 * matrix and state changes of its own, where the order doesn't matter (opaque or over what's drawn already).
 * Only with Vulkan ({@link #available}).
 */
public final class QuadBatch {
    /** Color, both texture coordinates and normal. */
    private static final int ATTRIBUTES = 1 | 2 | 4 | 8;

    private Vertices vertices;
    /** The modelview's scale when the first quad was added: the vertices are divided by it and drawn scaled by it. */
    private float scale = 1;

    /** Whether quads can be kept now: the renderer draws, and no list or glBegin is open. */
    public static boolean available() {
        return GL.renderer != null && Geometry.compiling == null && Geometry.immediateMode < 0;
    }

    public boolean isEmpty() {
        return vertices == null || vertices.count == 0;
    }

    /** Adds a quad: x, y, z, s, t of each corner. */
    public void quad(float[] corners) {
        if (vertices == null) {
            vertices = new Vertices(256);
        }
        State s = GL.state;
        float[] m = s.modelview.top;
        int color = Vertices.packColor(s.color[0], s.color[1], s.color[2], s.color[3]);
        float[] n = s.normal;
        float nx = m[0] * n[0] + m[4] * n[1] + m[8] * n[2];
        float ny = m[1] * n[0] + m[5] * n[1] + m[9] * n[2];
        float nz = m[2] * n[0] + m[6] * n[1] + m[10] * n[2];
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        float given = (float) Math.min(1, Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]));
        float unit = length == 0 ? 0 : given / length;
        int normal = Vertices.packNormal(nx * unit, ny * unit, nz * unit);
        if (vertices.count == 0) {
            scale = (float) Math.sqrt(m[0] * m[0] + m[1] * m[1] + m[2] * m[2]);
            if (!(scale > 0)) {
                scale = 1;
            }
        }
        float by = 1 / scale;
        long v = vertices.reserve(4);
        for (int i = 0; i < 20; i += 5, v += Vertices.SIZE) {
            float x = corners[i];
            float y = corners[i + 1];
            float z = corners[i + 2];
            MemoryUtil.memPutFloat(v, (m[0] * x + m[4] * y + m[8] * z + m[12]) * by);
            MemoryUtil.memPutFloat(v + 4, (m[1] * x + m[5] * y + m[9] * z + m[13]) * by);
            MemoryUtil.memPutFloat(v + 8, (m[2] * x + m[6] * y + m[10] * z + m[14]) * by);
            MemoryUtil.memPutInt(v + 12, color);
            MemoryUtil.memPutFloat(v + 16, corners[i + 3]);
            MemoryUtil.memPutFloat(v + 20, corners[i + 4]);
            MemoryUtil.memPutFloat(v + 24, s.texCoord[1][0]);
            MemoryUtil.memPutFloat(v + 28, s.texCoord[1][1]);
            MemoryUtil.memPutInt(v + 32, normal);
        }
        vertices.count += 4;
    }

    /** Draws the quads kept since the last call with the state as it is now (the matrix mode being modelview). */
    public void draw() {
        if (isEmpty()) {
            return;
        }
        if (GL.renderer != null) {
            GL.glPushMatrix();
            GL.glLoadIdentity();
            GL.glScalef(scale, scale, scale);
            GL.renderer.draw(vertices.address, vertices.count, dev.lich.ichor.vk.Renderer.TRIANGLES, true, ATTRIBUTES);
            GL.glPopMatrix();
        }
        vertices.clear();
    }
}
