package dev.lich.ichor.gl;

import dev.lich.ichor.options.Options;
import dev.lich.ichor.vk.Arena;
import dev.lich.ichor.vk.Renderer;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.lich.ichor.gl.GLC.*;
import static org.lwjgl.system.MemoryUtil.*;

/**
 * Where the game's vertices come from and where they go: glBegin/glEnd, client arrays (in client memory or in
 * buffer objects) and glDrawArrays/glDrawElements become runs of {@link Vertices}, with the primitive types
 * Vulkan doesn't have rewritten; then they are drawn, or kept in the display list being compiled.
 */
final class Geometry {
    /** One client array: glVertexPointer and friends. */
    static final class Array {
        boolean enabled;
        int size = 4;
        int type = GL_FLOAT;
        int stride;
        long address;
        GLBuffer buffer;
        long offset;

        void set(int size, int type, int stride, long address) {
            this.size = size;
            this.type = type;
            this.stride = stride;
            this.address = address;
            this.buffer = null;
        }

        /** With a buffer bound to GL_ARRAY_BUFFER the pointer is an offset into it. */
        void setOffset(int size, int type, int stride, long offset) {
            GLBuffer bound = arrayBuffer;
            if (bound == null) {
                set(size, type, stride, offset);
                return;
            }
            this.size = size;
            this.type = type;
            this.stride = stride;
            this.buffer = bound;
            this.offset = offset;
        }

        long base() {
            return buffer != null ? buffer.address + offset : address;
        }

        int stride() {
            return stride != 0 ? stride : size * typeSize(type);
        }

        boolean usable() {
            return enabled && base() != 0;
        }
    }

    /** A buffer object's contents, kept in native memory: draws read them on the CPU like client arrays. */
    static final class GLBuffer {
        final int id;
        long address;
        long size;

        GLBuffer(int id) {
            this.id = id;
        }

        void data(long source, long bytes) {
            if (bytes != size) {
                address = address == 0 ? nmemCalloc(1, Math.max(1, bytes)) : nmemRealloc(address, Math.max(1, bytes));
                size = bytes;
            }
            if (source != 0) {
                memCopy(source, address, bytes);
            } else {
                memSet(address, 0, bytes);
            }
        }

        void free() {
            if (address != 0) {
                nmemFree(address);
                address = 0;
            }
        }
    }

    /**
     * A compiled display list: state changes ({@link MatrixCommand}s and other {@link Runnable}s) and draws of
     * vertices in a static range. The commands are collected in a list while compiling and kept as an array after.
     */
    static final class DisplayList {
        /** While compiling; null after. */
        List<Object> commands = new ArrayList<>();
        Object[] code = new Object[0];
        Arena.Range range;
        /** The vertices of its draws in the compact terrain format ({@link Terrain}), if any. */
        Arena.Range compactRange;
        /** The list's work when it's a chunk section's ({@link #section}), or null. */
        Section section;
    }

    /**
     * A display list that only draws compact quads at a matrix of its own: a matrix push, translations, scales,
     * rotations or matrix products, one compact draw ({@link #addCompact}), a pop (1.7.10's chunk sections), or only
     * the draw (1.8.9's, which the game calls between a push, a translation and a pop of its own). Calling one leaves the matrix stack as it was, so the call is drawn at the current modelview
     * times {@code local} without running the matrix calls one by one: about half of what a section cost the render
     * thread was walking its commands and keeping the matrix stack.
     */
    private static final class Section {
        // The list's matrix, affine: its first three columns' x, y, z and its translation. Kept in fields, with what the
        // draw needs, so that a section is a few cache lines read in a row rather than an object graph.
        final float m0, m1, m2, m4, m5, m6, m8, m9, m10, m12, m13, m14;
        final long byteOffset;
        final int count;
        final int attributes;
        /** The draw's groups of quads by the way they face ({@link Terrain.Faces}), or null. */
        final int[] counts;
        final float down, up, north, south, west, east;
        /** Its record for the renderer's sections drawn by the GPU's reckoning, or -1. */
        int slot = -1;
        /** The block atlas's animated sprites its quads show ({@link AnimatedSprites}). */
        final long sprites;

        Section(float[] m, Draw draw) {
            sprites = draw.sprites();
            m0 = m[0];
            m1 = m[1];
            m2 = m[2];
            m4 = m[4];
            m5 = m[5];
            m6 = m[6];
            m8 = m[8];
            m9 = m[9];
            m10 = m[10];
            m12 = m[12];
            m13 = m[13];
            m14 = m[14];
            byteOffset = draw.byteOffset();
            count = draw.count();
            attributes = draw.attributes();
            Terrain.Faces faces = draw.faces();
            counts = faces == null ? null : faces.counts;
            float[] planes = faces == null ? new float[6] : faces.planes;
            down = planes[0];
            up = planes[1];
            north = planes[2];
            south = planes[3];
            west = planes[4];
            east = planes[5];
        }

        float[] matrix() {
            return new float[]{m0, m1, m2, 0, m4, m5, m6, 0, m8, m9, m10, 0, m12, m13, m14, 1};
        }

        float[] planes() {
            return new float[]{down, up, north, south, west, east};
        }

        /** {@link Terrain.Faces#visible}. */
        int visible(float x, float y, float z, float margin) {
            int mask = 1 << 6;
            if (y < down + margin) {
                mask |= 1;
            }
            if (y > up - margin) {
                mask |= 1 << 1;
            }
            if (z < north + margin) {
                mask |= 1 << 2;
            }
            if (z > south - margin) {
                mask |= 1 << 3;
            }
            if (x < west + margin) {
                mask |= 1 << 4;
            }
            if (x > east - margin) {
                mask |= 1 << 5;
            }
            return mask;
        }
    }

    /** A draw in a display list; {@code faces}: how its compact quads face, if they were grouped ({@link Terrain.Faces}). */
    private record Draw(long byteOffset, int count, int topology, boolean quads, int attributes, boolean compact, Terrain.Faces faces,
                        long sprites) {
    }

    /** Scratch for {@link #visibleFaces}. */
    private static final float[] inverse = new float[16];
    /** Scratch for {@link #drawSection}: the modelview a section is drawn at. */
    private static final float[] sectionModelview = new float[16];
    /** {@link #camera}'s answer. */
    private static float cameraX;
    private static float cameraY;
    private static float cameraZ;
    /**
     * {@link #visibleFaces}' last modelview's rotation and scale (its upper 3x3, column by column), that part's inverse,
     * and whether it keeps faces' winding: the chunk sections' modelviews differ only in their translations.
     */
    private static final float[] linear = new float[9];
    private static final float[] linearInverse = new float[9];
    private static boolean linearKeepsWinding;
    private static boolean linearKnown;

    static final Array vertex = new Array();
    static final Array color = new Array();
    static final Array normal = new Array();
    static final Array[] texCoord = {new Array(), new Array(), new Array(), new Array()};
    static int clientActiveTexture;

    static final Map<Integer, GLBuffer> buffers = new HashMap<>();
    private static int nextBuffer = 1;
    static GLBuffer arrayBuffer;
    static GLBuffer elementBuffer;

    /** The primitive glBegin started, or -1 outside glBegin/glEnd. */
    static int immediateMode = -1;
    /** Attributes given inside this glBegin/glEnd, as the shaders' attribute bits. */
    static int immediateAttributes;
    private static final Vertices immediate = new Vertices(1024);
    private static final Vertices arrays = new Vertices(4096);
    private static final Vertices converted = new Vertices(1024);
    private static final float[] savedCurrent = new float[4 + 3 + 8];
    /** The longest triangle strip {@link #emit} draws as triangles. */
    private static final int SMALL_STRIP = 16;

    private static DisplayList[] lists = new DisplayList[1024];
    private static int nextList = 1;
    /** The list being compiled, or null. */
    static DisplayList compiling;
    private static int compilingId;
    static boolean compileAndExecute;
    /** The texture the list being compiled bound last, if nothing but matrix calls and draws was recorded since, or -1. */
    private static int listTexture = -1;
    private static final Vertices listVertices = new Vertices(4096);
    /** The compiling list's vertices in the compact terrain format, {@link Renderer#COMPACT_VERTEX_SIZE} bytes each. */
    private static long compactAddress = nmemAlloc(4096L * Renderer.COMPACT_VERTEX_SIZE);
    private static int compactCapacity = 4096;
    private static int compactCount;
    private static int listDepth;

    private Geometry() {
    }

    static int typeSize(int type) {
        return switch (type) {
            case GL_BYTE, GL_UNSIGNED_BYTE -> 1;
            case GL_SHORT, GL_UNSIGNED_SHORT -> 2;
            case GL_DOUBLE -> 8;
            default -> 4;
        };
    }

    static Array texCoordArray() {
        return texCoord[clientActiveTexture & 3];
    }

    // ---------------------------------------------------------------------------------------- display lists

    /** Records a state change into the list being compiled; true if it must not also run now (GL_COMPILE). */
    static boolean record(Runnable command) {
        listTexture = -1;
        compiling.commands.add(command);
        return !compileAndExecute;
    }

    /**
     * {@link #record(Runnable)} for glBindTexture: not recorded when the list has just bound the same texture and only
     * drawn since (1.7.10's font renderer binds the font before every letter), so the draws around it can be one.
     */
    static boolean recordBind(int target, int texture) {
        if (target == GL_TEXTURE_2D && texture == listTexture) {
            return !compileAndExecute;
        }
        boolean recorded = record(() -> Textures.bind(target, texture));
        listTexture = target == GL_TEXTURE_2D ? texture : -1;
        return recorded;
    }

    /** {@link #record(Runnable)} for a matrix call. */
    static boolean record(MatrixCommand command) {
        compiling.commands.add(command);
        return !compileAndExecute;
    }

    static int genLists(int range) {
        if (range <= 0) {
            return 0;
        }
        int first = nextList;
        nextList += range;
        if (nextList > lists.length) {
            lists = Arrays.copyOf(lists, Math.max(lists.length * 2, nextList + 1024));
        }
        return first;
    }

    static void newList(int id, int mode) {
        if (compiling != null || id <= 0) {
            return;
        }
        compiling = new DisplayList();
        compilingId = id;
        compileAndExecute = mode == GL_COMPILE_AND_EXECUTE;
        listVertices.clear();
        compactCount = 0;
        listTexture = -1;
    }

    static void endList() {
        DisplayList list = compiling;
        if (list == null) {
            return;
        }
        compiling = null;
        list.code = list.commands.toArray();
        list.commands = null;
        list.section = section(list.code);
        Renderer renderer = GL.renderer;
        if (listVertices.count > 0 && renderer != null) {
            long bytes = (long) listVertices.count * Vertices.SIZE;
            list.range = renderer.allocateStatic(bytes);
            memCopy(listVertices.address, list.range.address(), bytes);
        }
        if (compactCount > 0 && renderer != null) {
            long bytes = (long) compactCount * Renderer.COMPACT_VERTEX_SIZE;
            list.compactRange = renderer.allocateCompact(bytes);
            memCopy(compactAddress, list.compactRange.address(), bytes);
        }
        Section section = list.section;
        if (section != null && renderer != null && list.compactRange != null) {
            section.slot = renderer.addSection(section.matrix(), list.compactRange, section.byteOffset, section.attributes,
                    section.counts, section.planes(), section.count);
        }
        if (compilingId >= lists.length) {
            lists = Arrays.copyOf(lists, Math.max(lists.length * 2, compilingId + 1024));
        }
        delete(compilingId);
        lists[compilingId] = list;
    }

    static void deleteLists(int first, int range) {
        for (int id = first; id < first + range && id < lists.length; id++) {
            if (id > 0) {
                delete(id);
            }
        }
    }

    private static void delete(int id) {
        DisplayList old = lists[id];
        if (old == null) {
            return;
        }
        lists[id] = null;
        if (old.range != null && GL.renderer != null) {
            GL.renderer.releaseStatic(old.range);
        }
        if (old.section != null && old.section.slot >= 0 && GL.renderer != null) {
            GL.renderer.releaseSection(old.section.slot);
        }
        if (old.compactRange != null && GL.renderer != null) {
            GL.renderer.releaseCompact(old.compactRange);
        }
    }

    static boolean isList(int id) {
        return id > 0 && id < lists.length && lists[id] != null;
    }

    static void callList(int id) {
        if (compiling != null) {
            record(() -> callList(id));
            if (!compileAndExecute) {
                return;
            }
            // Executing while compiling: the list's own commands run, and only the call is recorded.
            DisplayList recording = compiling;
            compiling = null;
            try {
                execute(id);
            } finally {
                compiling = recording;
            }
            return;
        }
        execute(id);
    }

    private static void execute(int id) {
        if (id <= 0 || id >= lists.length || listDepth > 64) {
            return;
        }
        DisplayList list = lists[id];
        if (list == null) {
            return;
        }
        Renderer sectionRenderer = GL.renderer;
        if (list.section != null && sectionRenderer != null && GL.state.matrixMode == GL_MODELVIEW) {
            drawSection(sectionRenderer, list, list.section);
            return;
        }
        listDepth++;
        try {
            Renderer renderer = GL.renderer;
            for (Object command : list.code) {
                if (command instanceof Draw draw) {
                    AnimatedSprites.listDrawn(draw.sprites());
                    if (renderer != null) {
                        if (draw.faces() != null && Options.FACE_CULLING.on()) {
                            renderer.drawCompactFaces(list.compactRange, draw.byteOffset(), draw.faces().counts,
                                    visibleFaces(draw.faces(), GL.state.modelview.top), draw.attributes(), GL.state.modelview.top);
                        } else if (draw.compact()) {
                            renderer.drawCompact(list.compactRange, draw.byteOffset(), draw.count(), draw.attributes());
                        } else {
                            renderer.drawStatic(list.range, draw.byteOffset(), draw.count(), draw.topology(), draw.quads(), draw.attributes());
                        }
                    }
                } else if (command instanceof MatrixCommand matrix) {
                    matrix.run();
                } else {
                    ((Runnable) command).run();
                }
            }
        } finally {
            listDepth--;
        }
    }

    /** The list's {@link Section}, if its commands are one's. */
    private static Section section(Object[] code) {
        int n = code.length;
        if (n == 1 && code[0] instanceof Draw only && only.compact()) {
            // 1.8.9's: the game moves the matrix to the section itself around the call.
            float[] identity = new float[16];
            Mat4.identity(identity);
            return new Section(identity, only);
        }
        if (n < 3 || !(code[0] instanceof MatrixCommand first) || first.op != MatrixCommand.PUSH
                || !(code[n - 1] instanceof MatrixCommand last) || last.op != MatrixCommand.POP) {
            return null;
        }
        float[] local = new float[16];
        Mat4.identity(local);
        float[] scratch = new float[16];
        Draw draw = null;
        for (int i = 1; i < n - 1; i++) {
            Object command = code[i];
            if (command instanceof Draw d && draw == null && d.compact()) {
                draw = d;
            } else if (command instanceof MatrixCommand matrix && draw == null) {
                float[] v = matrix.values;
                switch (matrix.op) {
                    case MatrixCommand.TRANSLATE -> Mat4.translate(local, v[0], v[1], v[2]);
                    case MatrixCommand.SCALE -> Mat4.scale(local, v[0], v[1], v[2]);
                    case MatrixCommand.ROTATE -> Mat4.rotate(local, v[0], v[1], v[2], v[3], scratch);
                    case MatrixCommand.MULTIPLY -> Mat4.multiply(local, v, local);
                    default -> {
                        return null;
                    }
                }
            } else {
                return null;
            }
        }
        // Affine, so that the modelview it's drawn at stays affine where the current one is (visibleFaces).
        if (draw == null || local[3] != 0 || local[7] != 0 || local[11] != 0 || local[15] != 1) {
            return null;
        }
        return new Section(local, draw);
    }

    /** Calls a {@link Section} list: its draw at the current modelview times the list's matrix. */
    private static void drawSection(Renderer renderer, DisplayList list, Section section) {
        renderer.sectionDraws++;
        AnimatedSprites.listDrawn(section.sprites);
        if (renderer.drawSectionOnGpu(list.compactRange, section.slot, section.counts != null)) {
            return;
        }
        // m = top * the list's matrix, whose last row is 0, 0, 0, 1.
        float[] t = GL.state.modelview.top;
        float[] m = sectionModelview;
        float t0 = t[0], t1 = t[1], t2 = t[2], t3 = t[3];
        float t4 = t[4], t5 = t[5], t6 = t[6], t7 = t[7];
        float t8 = t[8], t9 = t[9], t10 = t[10], t11 = t[11];
        Section s = section;
        m[0] = t0 * s.m0 + t4 * s.m1 + t8 * s.m2;
        m[1] = t1 * s.m0 + t5 * s.m1 + t9 * s.m2;
        m[2] = t2 * s.m0 + t6 * s.m1 + t10 * s.m2;
        m[3] = t3 * s.m0 + t7 * s.m1 + t11 * s.m2;
        m[4] = t0 * s.m4 + t4 * s.m5 + t8 * s.m6;
        m[5] = t1 * s.m4 + t5 * s.m5 + t9 * s.m6;
        m[6] = t2 * s.m4 + t6 * s.m5 + t10 * s.m6;
        m[7] = t3 * s.m4 + t7 * s.m5 + t11 * s.m6;
        m[8] = t0 * s.m8 + t4 * s.m9 + t8 * s.m10;
        m[9] = t1 * s.m8 + t5 * s.m9 + t9 * s.m10;
        m[10] = t2 * s.m8 + t6 * s.m9 + t10 * s.m10;
        m[11] = t3 * s.m8 + t7 * s.m9 + t11 * s.m10;
        m[12] = t0 * s.m12 + t4 * s.m13 + t8 * s.m14 + t[12];
        m[13] = t1 * s.m12 + t5 * s.m13 + t9 * s.m14 + t[13];
        m[14] = t2 * s.m12 + t6 * s.m13 + t10 * s.m14 + t[14];
        m[15] = t3 * s.m12 + t7 * s.m13 + t11 * s.m14 + t[15];
        if (s.counts != null && Options.FACE_CULLING.on()) {
            int visible = camera(m) ? s.visible(cameraX, cameraY, cameraZ, 0.125f) : (1 << Terrain.Faces.GROUPS) - 1;
            renderer.drawCompactFaces(list.compactRange, s.byteOffset, s.counts, visible, s.attributes, m);
        } else {
            renderer.drawCompact(list.compactRange, s.byteOffset, s.count, s.attributes, m);
        }
    }

    // ---------------------------------------------------------------------------------------- buffers

    static int genBuffer() {
        int id = nextBuffer++;
        buffers.put(id, new GLBuffer(id));
        return id;
    }

    static void bindBuffer(int target, int id) {
        GLBuffer buffer = id == 0 ? null : buffers.computeIfAbsent(id, GLBuffer::new);
        if (target == GL_ARRAY_BUFFER) {
            arrayBuffer = buffer;
        } else if (target == GL_ELEMENT_ARRAY_BUFFER) {
            elementBuffer = buffer;
        }
    }

    static GLBuffer bound(int target) {
        return target == GL_ARRAY_BUFFER ? arrayBuffer : target == GL_ELEMENT_ARRAY_BUFFER ? elementBuffer : null;
    }

    static void deleteBuffer(int id) {
        GLBuffer buffer = buffers.remove(id);
        if (buffer == null) {
            return;
        }
        if (arrayBuffer == buffer) {
            arrayBuffer = null;
        }
        if (elementBuffer == buffer) {
            elementBuffer = null;
        }
        // Arrays that point into it keep reading it until they're pointed elsewhere, as in OpenGL.
        if (vertex.buffer != buffer && color.buffer != buffer && normal.buffer != buffer
                && texCoord[0].buffer != buffer && texCoord[1].buffer != buffer) {
            buffer.free();
        }
    }

    // ---------------------------------------------------------------------------------------- immediate mode

    static void begin(int mode) {
        if (immediateMode >= 0) {
            return;
        }
        immediateMode = mode;
        immediateAttributes = 0;
        immediate.clear();
        if (compiling != null && !compileAndExecute) {
            // GL_COMPILE leaves the current attributes as they were; glColor inside glBegin only feeds vertices.
            State s = GL.state;
            System.arraycopy(s.color, 0, savedCurrent, 0, 4);
            System.arraycopy(s.normal, 0, savedCurrent, 4, 3);
            System.arraycopy(s.texCoord[0], 0, savedCurrent, 7, 4);
            System.arraycopy(s.texCoord[1], 0, savedCurrent, 11, 4);
        }
    }

    static void end() {
        int mode = immediateMode;
        if (mode < 0) {
            return;
        }
        immediateMode = -1;
        if (compiling != null && !compileAndExecute) {
            State s = GL.state;
            System.arraycopy(savedCurrent, 0, s.color, 0, 4);
            System.arraycopy(savedCurrent, 4, s.normal, 0, 3);
            System.arraycopy(savedCurrent, 7, s.texCoord[0], 0, 4);
            System.arraycopy(savedCurrent, 11, s.texCoord[1], 0, 4);
        }
        emit(immediate, mode, immediateAttributes);
    }

    /** glVertex inside glBegin/glEnd: a vertex with the current attributes. */
    static void vertex(float x, float y, float z) {
        if (immediateMode < 0) {
            return;
        }
        State s = GL.state;
        long v = immediate.reserve(1);
        memPutFloat(v, x);
        memPutFloat(v + 4, y);
        memPutFloat(v + 8, z);
        memPutInt(v + 12, Vertices.packColor(s.color[0], s.color[1], s.color[2], s.color[3]));
        memPutFloat(v + 16, s.texCoord[0][0]);
        memPutFloat(v + 20, s.texCoord[0][1]);
        memPutFloat(v + 24, s.texCoord[1][0]);
        memPutFloat(v + 28, s.texCoord[1][1]);
        memPutInt(v + 32, Vertices.packNormal(s.normal[0], s.normal[1], s.normal[2]));
        immediate.count++;
    }

    /**
     * A letter of the game's text ({@link GL#glyph}): a strip of four vertices (x, y, z, s, t each) drawn as a quad
     * written straight into the renderer's stream, with texture coordinates and the current color, as the strip
     * would be. The quad's corners are the strip's second, fourth, third and first, so that its diagonal (the
     * renderer's quads are drawn 0 1 2, 2 3 0) is the strip's and its triangles are the strip's, wound the same way.
     */
    static void glyph(float[] strip) {
        State s = GL.state;
        // What the glTexCoord calls inside glBegin/glEnd leave current.
        float[] current = s.texCoord[0];
        current[0] = strip[18];
        current[1] = strip[19];
        current[2] = 0f;
        current[3] = 1f;
        Renderer renderer = GL.renderer;
        long v = renderer.streamVertices(4);
        if (v == 0) {
            return;
        }
        glyphVertex(v, strip, 5);
        glyphVertex(v + Vertices.SIZE, strip, 15);
        glyphVertex(v + 2L * Vertices.SIZE, strip, 10);
        glyphVertex(v + 3L * Vertices.SIZE, strip, 0);
        renderer.drawStreamed(4, Renderer.TRIANGLES, true, 2);
    }

    /** One of {@link #glyph}'s vertices, every field written front to back (the stream is write-combined memory). */
    private static void glyphVertex(long v, float[] strip, int at) {
        memPutFloat(v, strip[at]);
        memPutFloat(v + 4, strip[at + 1]);
        memPutFloat(v + 8, strip[at + 2]);
        memPutInt(v + 12, 0);
        memPutFloat(v + 16, strip[at + 3]);
        memPutFloat(v + 20, strip[at + 4]);
        memPutLong(v + 24, 0L);
        memPutInt(v + 32, 0);
    }

    // ---------------------------------------------------------------------------------------- arrays

    private static int arrayAttributes() {
        int attributes = 0;
        if (color.usable()) {
            attributes |= 1;
        }
        if (texCoord[0].usable()) {
            attributes |= 2;
        }
        if (texCoord[1].usable()) {
            attributes |= 4;
        }
        if (normal.usable()) {
            attributes |= 8;
        }
        return attributes;
    }

    static void drawArrays(int mode, int first, int count) {
        if (count <= 0 || !vertex.usable()) {
            return;
        }
        drawArrays(mode, first, count, 0, 0);
    }

    /** glDrawElements with indices at {@code indices} (client memory) or, with an element buffer, at that offset. */
    static void drawElements(int mode, int count, int type, long indices, boolean offsetIntoBuffer) {
        if (count <= 0 || !vertex.usable()) {
            return;
        }
        long base = indices;
        if (offsetIntoBuffer) {
            if (elementBuffer == null || elementBuffer.address == 0) {
                return;
            }
            base = elementBuffer.address + indices;
        }
        if (base == 0) {
            return;
        }
        drawArrays(mode, 0, count, base, type);
    }

    /**
     * Draws {@code count} array elements: {@code first} onwards, or those {@code indices} (of {@code indexType}) lists.
     * Where the primitive needs no rewriting, no list is being compiled and the arrays have a layout {@link #convert}
     * has a loop for, the vertices are converted straight into the renderer's stream, which saves copying them there.
     */
    private static void drawArrays(int mode, int first, int count, long indices, int indexType) {
        int attributes = arrayAttributes();
        Renderer renderer = GL.renderer;
        int topology = directTopology(mode);
        if (compiling == null && renderer != null && topology >= 0 && common(attributes)) {
            count = switch (mode) {
                case GL_LINES, GL_QUAD_STRIP -> count & ~1;
                case GL_TRIANGLES -> count - count % 3;
                case GL_QUADS -> count & ~3;
                default -> count;
            };
            long target = renderer.streamVertices(count);
            if (target != 0) {
                convert(target, first, count, indices, indexType, attributes);
                if (AnimatedSprites.watching && (attributes & 2) != 0) {
                    // The game's texture coordinates when they're in order; through the stream only for indexed draws.
                    if (indices == 0) {
                        Array uv = texCoord[0];
                        AnimatedSprites.drawn(uv.base() + (long) first * uv.stride(), uv.stride(), count, mode == GL_QUADS, mode == GL_TRIANGLES);
                    } else {
                        AnimatedSprites.drawn(target + 16, Vertices.SIZE, count, mode == GL_QUADS, mode == GL_TRIANGLES);
                    }
                }
                renderer.drawStreamed(count, topology, mode == GL_QUADS, attributes);
            }
            return;
        }
        arrays.clear();
        convert(arrays.reserve(count), first, count, indices, indexType, attributes);
        arrays.count = count;
        emit(arrays, mode, attributes);
    }

    /** The renderer's topology for a primitive {@link #emit} doesn't have to rewrite, or -1. */
    private static int directTopology(int mode) {
        return switch (mode) {
            case GL_POINTS -> Renderer.POINTS;
            case GL_LINES -> Renderer.LINES;
            case GL_LINE_STRIP -> Renderer.LINE_STRIP;
            case GL_TRIANGLES, GL_QUADS -> Renderer.TRIANGLES;
            case GL_TRIANGLE_STRIP, GL_QUAD_STRIP -> Renderer.TRIANGLE_STRIP;
            default -> -1;
        };
    }

    private static int index(long indices, int type, int i) {
        return switch (type) {
            case GL_UNSIGNED_BYTE -> memGetByte(indices + i) & 0xFF;
            case GL_UNSIGNED_SHORT -> memGetShort(indices + 2L * i) & 0xFFFF;
            default -> memGetInt(indices + 4L * i);
        };
    }

    /**
     * Converts {@code count} array elements to vertices at {@code target}: elements {@code first} onwards, or, if
     * {@code indices} isn't 0, the ones it lists. The layouts the game's Tessellator uses (float positions and
     * texture coordinates, byte colors and normals, short lightmap coordinates; {@link #common}) take a loop with
     * every array's address and stride read once; anything else goes through {@link #fetch}, a component at a time.
     */
    private static void convert(long target, int first, int count, long indices, int indexType, int attributes) {
        if (!common(attributes)) {
            for (int i = 0; i < count; i++) {
                fetch(indices == 0 ? first + i : index(indices, indexType, i), target + (long) i * Vertices.SIZE, attributes);
            }
            return;
        }
        Array t1 = texCoord[1];
        boolean xyz = vertex.size == 3;
        long vb = vertex.base();
        long vs = vertex.stride();
        boolean hasColor = (attributes & 1) != 0;
        long cb = hasColor ? color.base() : 0;
        long cs = hasColor ? color.stride() : 0;
        boolean hasTex0 = (attributes & 2) != 0;
        long t0b = hasTex0 ? texCoord[0].base() : 0;
        long t0s = hasTex0 ? texCoord[0].stride() : 0;
        boolean hasTex1 = (attributes & 4) != 0;
        boolean tex1Short = hasTex1 && t1.type == GL_SHORT;
        long t1b = hasTex1 ? t1.base() : 0;
        long t1s = hasTex1 ? t1.stride() : 0;
        boolean hasNormal = (attributes & 8) != 0;
        long nb = hasNormal ? normal.base() : 0;
        long ns = hasNormal ? normal.stride() : 0;
        // Every field is written, zero where there's no array, front to back: the target may be write-combined video
        // memory, where a vertex with gaps costs partial writes over the bus.
        long v = target;
        for (int i = 0; i < count; i++, v += Vertices.SIZE) {
            long index = indices == 0 ? first + i : index(indices, indexType, i);
            long p = vb + index * vs;
            memPutFloat(v, memGetFloat(p));
            memPutFloat(v + 4, memGetFloat(p + 4));
            memPutFloat(v + 8, xyz ? memGetFloat(p + 8) : 0f);
            memPutInt(v + 12, hasColor ? memGetInt(cb + index * cs) : 0);
            if (hasTex0) {
                long q = t0b + index * t0s;
                memPutFloat(v + 16, memGetFloat(q));
                memPutFloat(v + 20, memGetFloat(q + 4));
            } else {
                memPutLong(v + 16, 0L);
            }
            if (hasTex1) {
                long q = t1b + index * t1s;
                if (tex1Short) {
                    memPutFloat(v + 24, memGetShort(q));
                    memPutFloat(v + 28, memGetShort(q + 2));
                } else {
                    memPutFloat(v + 24, memGetFloat(q));
                    memPutFloat(v + 28, memGetFloat(q + 4));
                }
            } else {
                memPutLong(v + 24, 0L);
            }
            if (hasNormal) {
                long q = nb + index * ns;
                memPutInt(v + 32, (memGetShort(q) & 0xFFFF) | (memGetByte(q + 2) & 0xFF) << 16);
            } else {
                memPutInt(v + 32, 0);
            }
        }
    }

    /** Whether the arrays have the layout {@link #convert}'s loop takes: the Tessellator's, and the like. */
    private static boolean common(int attributes) {
        Array t1 = texCoord[1];
        return vertex.type == GL_FLOAT && vertex.size <= 3
                && ((attributes & 1) == 0 || color.type == GL_UNSIGNED_BYTE && color.size == 4)
                && ((attributes & 2) == 0 || texCoord[0].type == GL_FLOAT && texCoord[0].size == 2)
                && ((attributes & 4) == 0 || t1.size == 2 && (t1.type == GL_FLOAT || t1.type == GL_SHORT))
                && ((attributes & 8) == 0 || normal.type == GL_BYTE);
    }

    /** Converts array element {@code index} to one vertex at {@code v}. */
    private static void fetch(int index, long v, int attributes) {
        Array a = vertex;
        long p = a.base() + (long) index * a.stride();
        memPutFloat(v, component(p, a.type, 0));
        memPutFloat(v + 4, a.size > 1 ? component(p, a.type, 1) : 0f);
        float z = a.size > 2 ? component(p, a.type, 2) : 0f;
        if (a.size > 3) {
            float w = component(p, a.type, 3);
            if (w != 1f && w != 0f) {
                memPutFloat(v, memGetFloat(v) / w);
                memPutFloat(v + 4, memGetFloat(v + 4) / w);
                z /= w;
            }
        }
        memPutFloat(v + 8, z);
        if ((attributes & 1) != 0) {
            Array c = color;
            long q = c.base() + (long) index * c.stride();
            if (c.type == GL_UNSIGNED_BYTE) {
                memPutInt(v + 12, c.size >= 4 ? memGetInt(q) : (memGetShort(q) & 0xFFFF) | (memGetByte(q + 2) & 0xFF) << 16 | 0xFF000000);
            } else {
                float r = normalized(q, c.type, 0);
                float g = normalized(q, c.type, 1);
                float b = normalized(q, c.type, 2);
                float alpha = c.size >= 4 ? normalized(q, c.type, 3) : 1f;
                memPutInt(v + 12, Vertices.packColor(r, g, b, alpha));
            }
        }
        for (int unit = 0; unit < 2; unit++) {
            if ((attributes & (2 << unit)) != 0) {
                Array t = texCoord[unit];
                long q = t.base() + (long) index * t.stride();
                memPutFloat(v + 16 + unit * 8L, component(q, t.type, 0));
                memPutFloat(v + 20 + unit * 8L, t.size > 1 ? component(q, t.type, 1) : 0f);
            }
        }
        if ((attributes & 8) != 0) {
            Array n = normal;
            long q = n.base() + (long) index * n.stride();
            if (n.type == GL_BYTE) {
                memPutInt(v + 32, (memGetShort(q) & 0xFFFF) | (memGetByte(q + 2) & 0xFF) << 16);
            } else {
                memPutInt(v + 32, Vertices.packNormal(normalized(q, n.type, 0), normalized(q, n.type, 1), normalized(q, n.type, 2)));
            }
        }
    }

    /** Component {@code i} as a number: integers are taken as they are. */
    private static float component(long p, int type, int i) {
        return switch (type) {
            case GL_FLOAT -> memGetFloat(p + 4L * i);
            case GL_SHORT -> memGetShort(p + 2L * i);
            case GL_UNSIGNED_SHORT -> memGetShort(p + 2L * i) & 0xFFFF;
            case GL_INT -> memGetInt(p + 4L * i);
            case GL_UNSIGNED_INT -> memGetInt(p + 4L * i) & 0xFFFFFFFFL;
            case GL_DOUBLE -> (float) memGetDouble(p + 8L * i);
            case GL_BYTE -> memGetByte(p + i);
            case GL_UNSIGNED_BYTE -> memGetByte(p + i) & 0xFF;
            default -> 0f;
        };
    }

    /** Component {@code i} as colors and normals take it: integers map to [0, 1] or [-1, 1]. */
    private static float normalized(long p, int type, int i) {
        return switch (type) {
            case GL_FLOAT -> memGetFloat(p + 4L * i);
            case GL_DOUBLE -> (float) memGetDouble(p + 8L * i);
            case GL_UNSIGNED_BYTE -> (memGetByte(p + i) & 0xFF) / 255f;
            case GL_BYTE -> Math.max(-1f, memGetByte(p + i) / 127f);
            case GL_UNSIGNED_SHORT -> (memGetShort(p + 2L * i) & 0xFFFF) / 65535f;
            case GL_SHORT -> Math.max(-1f, memGetShort(p + 2L * i) / 32767f);
            case GL_UNSIGNED_INT -> (float) ((memGetInt(p + 4L * i) & 0xFFFFFFFFL) / 4294967295.0);
            case GL_INT -> (float) Math.max(-1.0, memGetInt(p + 4L * i) / 2147483647.0);
            default -> 0f;
        };
    }

    // ---------------------------------------------------------------------------------------- primitives

    /**
     * Adds a draw to the list being compiled: to the draw before it when nothing was recorded in between and their
     * vertices lie next to each other, so a model's boxes (a draw a face) or a line of text (one a letter) are one
     * draw when the list is called.
     */
    private static void addDraw(DisplayList list, Draw draw) {
        int last = list.commands.size() - 1;
        if (last >= 0 && list.commands.get(last) instanceof Draw before && !before.compact() && before.quads() == draw.quads()
                && before.topology() == draw.topology() && before.attributes() == draw.attributes()
                && (draw.topology() == Renderer.TRIANGLES || draw.topology() == Renderer.LINES)
                && before.byteOffset() + (long) before.count() * Vertices.SIZE == draw.byteOffset()) {
            list.commands.set(last, new Draw(before.byteOffset(), before.count() + draw.count(), draw.topology(), draw.quads(),
                    draw.attributes(), false, null, before.sprites() | draw.sprites()));
            return;
        }
        list.commands.add(draw);
    }

    /** Rewrites primitives Vulkan lacks, then draws the vertices or adds them to the list being compiled. */
    private static void emit(Vertices source, int mode, int attributes) {
        int count = source.count;
        Vertices vertices = source;
        int topology;
        boolean quads = false;
        switch (mode) {
            case GL_POINTS -> topology = Renderer.POINTS;
            case GL_LINES -> {
                topology = Renderer.LINES;
                count &= ~1;
            }
            case GL_LINE_STRIP -> topology = Renderer.LINE_STRIP;
            case GL_LINE_LOOP -> {
                topology = Renderer.LINE_STRIP;
                if (count >= 2) {
                    converted.clear();
                    for (int i = 0; i < count; i++) {
                        converted.copyFrom(source, i);
                    }
                    converted.copyFrom(source, 0);
                    vertices = converted;
                    count = converted.count;
                }
            }
            case GL_TRIANGLES -> {
                topology = Renderer.TRIANGLES;
                count -= count % 3;
            }
            case GL_TRIANGLE_STRIP -> {
                topology = Renderer.TRIANGLE_STRIP;
                if (count >= 3 && count <= SMALL_STRIP) {
                    // Short strips (the game's text is one of four vertices a letter) as triangles, the strip's own
                    // (odd ones turned back, as OpenGL does), so the renderer can join them into one draw.
                    topology = Renderer.TRIANGLES;
                    converted.clear();
                    for (int i = 0; i + 2 < count; i++) {
                        boolean odd = (i & 1) != 0;
                        converted.copyFrom(source, odd ? i + 1 : i);
                        converted.copyFrom(source, odd ? i : i + 1);
                        converted.copyFrom(source, i + 2);
                    }
                    vertices = converted;
                    count = converted.count;
                }
            }
            case GL_TRIANGLE_FAN, GL_POLYGON -> {
                // Fans as triangles, so the renderer needs no pipelines with a fan topology.
                topology = Renderer.TRIANGLES;
                converted.clear();
                for (int i = 1; i + 1 < count; i++) {
                    converted.copyFrom(source, 0);
                    converted.copyFrom(source, i);
                    converted.copyFrom(source, i + 1);
                }
                vertices = converted;
                count = converted.count;
            }
            case GL_QUADS -> {
                topology = Renderer.TRIANGLES;
                quads = true;
                count &= ~3;
            }
            case GL_QUAD_STRIP -> {
                topology = Renderer.TRIANGLE_STRIP;
                count &= ~1;
            }
            default -> {
                return;
            }
        }
        if (count <= 0) {
            return;
        }
        DisplayList list = compiling;
        long sprites = list != null && AnimatedSprites.watching && (attributes & 2) != 0 && (quads || topology == Renderer.TRIANGLES)
                ? AnimatedSprites.mask(vertices.address, count, quads) : 0;
        if (list != null && Terrain.compiling && quads && attributes == 7 && compact(vertices, count)) {
            Terrain.Faces faces = Terrain.pending != null && Terrain.pending.vertices == count ? Terrain.pending : null;
            Terrain.pending = null;
            list.commands.add(new Draw((long) (compactCount - count) * Renderer.COMPACT_VERTEX_SIZE, count, topology, true, attributes, true, faces,
                    sprites));
            if (!compileAndExecute) {
                return;
            }
        } else if (list != null) {
            if (Terrain.compiling && Terrain.stamping() && attributes == 7) {
                unstamp(vertices, count);
            }
            long offset = (long) listVertices.count * Vertices.SIZE;
            long target = listVertices.reserve(count);
            MemoryUtil.memCopy(vertices.address, target, (long) count * Vertices.SIZE);
            listVertices.count += count;
            addDraw(list, new Draw(offset, count, topology, quads, attributes, false, null, sprites));
            if (!compileAndExecute) {
                return;
            }
        }
        Renderer renderer = GL.renderer;
        if (renderer != null) {
            AnimatedSprites.drawn(vertices.address + 16, Vertices.SIZE, count, quads, topology == Renderer.TRIANGLES);
            renderer.draw(vertices.address, count, topology, quads, attributes);
        }
    }

    // ---------------------------------------------------------------------------------------- compact terrain

    /**
     * The groups of a section's quads ({@link Terrain.Faces}) whose fronts the camera may see, as bits: where the
     * camera is in the section's coordinates, the inverse of the modelview applied to the eye (the projection's own
     * shifts, as anaglyph's, are within the margin). All of them where the GPU wouldn't cull back faces as OpenGL's
     * defaults do (culling off, front faces clockwise, front faces culled, or a mirroring modelview), as then every
     * quad is seen from both sides.
     */
    private static int visibleFaces(Terrain.Faces faces, float[] m) {
        return camera(m) ? faces.visible(cameraX, cameraY, cameraZ, 0.125f) : (1 << Terrain.Faces.GROUPS) - 1;
    }

    /**
     * Where the camera is in the coordinates the modelview {@code m} maps from, into {@link #cameraX} and the others;
     * false when every way quads face must be drawn (see {@link #visibleFaces}).
     */
    private static boolean camera(float[] m) {
        State s = GL.state;
        if (!s.cullFace || s.cullFaceMode != GL_BACK || s.frontFace != GL_CCW) {
            return false;
        }
        if (m[3] == 0 && m[7] == 0 && m[11] == 0 && m[15] == 1) {
            // An affine modelview (the usual one): the camera is at -L^-1 t for its upper 3x3 L and translation t, and
            // L^-1 is kept while L stays the same, so a section costs a 3x3 product, not a 4x4 inverse.
            float[] l = linear;
            if (!linearKnown || l[0] != m[0] || l[1] != m[1] || l[2] != m[2] || l[3] != m[4] || l[4] != m[5] || l[5] != m[6]
                    || l[6] != m[8] || l[7] != m[9] || l[8] != m[10]) {
                l[0] = m[0];
                l[1] = m[1];
                l[2] = m[2];
                l[3] = m[4];
                l[4] = m[5];
                l[5] = m[6];
                l[6] = m[8];
                l[7] = m[9];
                l[8] = m[10];
                linearKnown = true;
                float determinant = m[0] * (m[5] * m[10] - m[9] * m[6]) - m[4] * (m[1] * m[10] - m[9] * m[2]) + m[8] * (m[1] * m[6] - m[5] * m[2]);
                linearKeepsWinding = determinant > 0 && Mat4.invert(m, inverse);
                if (linearKeepsWinding) {
                    float[] li = linearInverse;
                    li[0] = inverse[0];
                    li[1] = inverse[1];
                    li[2] = inverse[2];
                    li[3] = inverse[4];
                    li[4] = inverse[5];
                    li[5] = inverse[6];
                    li[6] = inverse[8];
                    li[7] = inverse[9];
                    li[8] = inverse[10];
                }
            }
            if (!linearKeepsWinding) {
                return false;
            }
            float[] li = linearInverse;
            float tx = m[12];
            float ty = m[13];
            float tz = m[14];
            cameraX = -(li[0] * tx + li[3] * ty + li[6] * tz);
            cameraY = -(li[1] * tx + li[4] * ty + li[7] * tz);
            cameraZ = -(li[2] * tx + li[5] * ty + li[8] * tz);
            return true;
        }
        if (!Mat4.invert(m, inverse)) {
            return false;
        }
        float determinant = m[0] * (m[5] * m[10] - m[9] * m[6]) - m[4] * (m[1] * m[10] - m[9] * m[2]) + m[8] * (m[1] * m[6] - m[5] * m[2]);
        float w = inverse[15];
        if (determinant <= 0 || w == 0) {
            return false;
        }
        cameraX = inverse[12] / w;
        cameraY = inverse[13] / w;
        cameraZ = inverse[14] / w;
        return true;
    }

    /**
     * Appends the vertices to the compiling list's compact ones ({@link Terrain}), if every one fits: the position
     * within [-8, 24) of the section's origin, taken to 1/2048 of a block, and the lightmap coordinate whole numbers
     * from 0 to 255 (the game's light is 0 to 240). Else nothing is added and the list keeps them in full.
     * <pre>
     *  0 position  3 x unsigned short: (p + 8) * 2048
     *  6 lightmap  2 x unsigned byte: block light, sky light (the Tessellator's two shorts)
     *  8 color     4 x unsigned byte
     * 12 texcoord  2 x float; with a shader pack 2 x unsigned short, and
     * 16           what the pack is told of the block ({@link Terrain#blocks})
     * </pre>
     */
    private static boolean compact(Vertices vertices, int count) {
        reserveCompact(count);
        long target = compactAddress + (long) compactCount * Renderer.COMPACT_VERTEX_SIZE;
        int[] table = Terrain.blocks();
        for (int i = 0; i < count; i++, target += Renderer.COMPACT_VERTEX_SIZE) {
            long v = vertices.at(i);
            int x = Math.round((memGetFloat(v) + 8f) * 2048f);
            int y = Math.round((memGetFloat(v + 4) + 8f) * 2048f);
            int z = Math.round((memGetFloat(v + 8) + 8f) * 2048f);
            float s = memGetFloat(v + 24);
            float t = memGetFloat(v + 28);
            int block = (int) s;
            int sky = (int) t;
            boolean whole = block == s && sky == t;
            int stamp = 0;
            if (table != null) {
                stamp = Terrain.block(table, block, sky);
                block &= 0xFF;
                sky &= 0xFF;
            }
            if ((x | y | z) >>> 16 != 0 || !whole || (block | sky) >>> 8 != 0) {
                return false;
            }
            memPutShort(target, (short) x);
            memPutShort(target + 2, (short) y);
            memPutShort(target + 4, (short) z);
            memPutShort(target + 6, (short) (block | sky << 8));
            memPutInt(target + 8, memGetInt(v + 12));
            if (table != null) {
                memPutInt(target + 12, Terrain.texCoord(memGetFloat(v + 16), memGetFloat(v + 20)));
                memPutInt(target + 16, stamp);
            } else {
                memPutLong(target + 12, memGetLong(v + 16));
            }
        }
        compactCount += count;
        return true;
    }

    /** Takes blocks' states out of the lightmap coordinates ({@link Terrain#stamp}) of vertices that stay in full. */
    private static void unstamp(Vertices vertices, int count) {
        for (int i = 0; i < count; i++) {
            long v = vertices.at(i);
            memPutFloat(v + 24, (int) memGetFloat(v + 24) & 0xFF);
            memPutFloat(v + 28, (int) memGetFloat(v + 28) & 0xFF);
        }
    }

    /** Room for {@code count} more compact vertices. */
    private static void reserveCompact(int count) {
        if (compactCount + count > compactCapacity) {
            int grown = Math.max(compactCapacity * 2, compactCount + count);
            compactAddress = nmemRealloc(compactAddress, (long) grown * Renderer.COMPACT_VERTEX_SIZE);
            compactCapacity = grown;
        }
    }

    /**
     * {@link Terrain#add}: quads already in the compact format (5 ints a vertex) into the list being compiled, as
     * {@link #emit} would add them from the Tessellator's arrays (colour, texture and lightmap coordinates: attributes
     * 7). Only while a list is compiled for later (GL_COMPILE), as the game compiles its chunk sections.
     */
    static boolean addCompact(int[] data, int count, Terrain.Faces faces, long sprites) {
        DisplayList list = compiling;
        if (list == null || compileAndExecute || GL.renderer == null) {
            return false;
        }
        if (count <= 0) {
            return true;
        }
        reserveCompact(count);
        memIntBuffer(compactAddress + (long) compactCount * Renderer.COMPACT_VERTEX_SIZE, count * 5).put(data, 0, count * 5);
        list.commands.add(new Draw((long) compactCount * Renderer.COMPACT_VERTEX_SIZE, count, Renderer.TRIANGLES, true, 7, true,
                faces != null && faces.vertices == count ? faces : null, sprites));
        compactCount += count;
        return true;
    }
}
