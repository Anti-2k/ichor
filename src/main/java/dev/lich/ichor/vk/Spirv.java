package dev.lich.ichor.vk;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads what a compiled program needs from its SPIR-V: the layout of its loose uniforms (the block Vulkan's relaxed
 * GLSL rules gather them into), and its samplers; and sets their descriptor sets and bindings, which OpenGL
 * decides at draw time (the texture unit a sampler uniform names) and SPIR-V has as literals.
 */
public final class Spirv {
    public static final int FLOAT = 0, INT = 1, UINT = 2, BOOL = 3;
    private static final int OP_NAME = 5, OP_MEMBER_NAME = 6, OP_TYPE_BOOL = 20, OP_TYPE_INT = 21, OP_TYPE_FLOAT = 22,
            OP_TYPE_VECTOR = 23, OP_TYPE_MATRIX = 24, OP_TYPE_IMAGE = 25, OP_TYPE_SAMPLED_IMAGE = 27, OP_TYPE_ARRAY = 28,
            OP_TYPE_STRUCT = 30, OP_TYPE_POINTER = 32, OP_CONSTANT = 43, OP_VARIABLE = 59, OP_DECORATE = 71,
            OP_MEMBER_DECORATE = 72;
    private static final int OP_EXECUTION_MODE = 16, MODE_LOCAL_SIZE = 17, DECORATION_BUFFER_BLOCK = 3, STORAGE_IMAGE = 2;
    /** The renderer's own descriptor set; buffers a program declares itself are in another. */
    private static final int OWN_SET = 3;
    private static final int DECORATION_ARRAY_STRIDE = 6, DECORATION_MATRIX_STRIDE = 7, DECORATION_BINDING = 33,
            DECORATION_DESCRIPTOR_SET = 34, DECORATION_OFFSET = 35;
    private static final int STORAGE_UNIFORM_CONSTANT = 0, STORAGE_UNIFORM = 2;
    /** The struct Vulkan's relaxed rules put a program's loose uniforms in. */
    private static final String DEFAULT_BLOCK = "gl_DefaultUniformBlock";

    /** A loose uniform: where it is in the block, and its shape. */
    public record Member(String name, int offset, int type, int components, int columns, int matrixStride,
                         int arrayLength, int arrayStride) {
    }

    /** A sampler: its name, dimensions ({@code 1, 2, 3}, or 4 for a cube map) and whether it compares (shadow). */
    public record Sampler(String name, int dimensions, boolean shadow) {
    }

    /** An image a program reads and writes texels of: its name and dimensions, as a sampler's. */
    public record StorageImage(String name, int dimensions) {
    }

    private final int[] words;
    public final List<StorageImage> images = new ArrayList<>();
    /** The bindings of the storage buffers a program declares; {@link #buffer} names them for {@link #withBindings}. */
    public final List<Integer> buffers = new ArrayList<>();
    /** A compute shader's group, in invocations. */
    public final int[] localSize = {1, 1, 1};
    /** The loose uniforms, by name, and the block's size in bytes (0 without any). */
    public final Map<String, Member> uniforms = new HashMap<>();
    public final int uniformBlockSize;
    public final List<Sampler> samplers = new ArrayList<>();
    /** Where the set and binding literals are: by variable name ("" for the loose uniforms' block). */
    private final Map<String, int[]> bindingWords = new HashMap<>();

    /** The name of the storage buffer declared with a binding: the variable often has none. */
    public static String buffer(int binding) {
        return "buffer " + binding;
    }

    public Spirv(byte[] code) {
        Set<Integer> bufferBlocks = new HashSet<>();
        IntBufferReader reader = new IntBufferReader(code);
        words = reader.words;
        Map<Integer, String> names = new HashMap<>();
        Map<Long, String> memberNames = new HashMap<>();
        Map<Integer, int[]> decorationWords = new HashMap<>(); // id -> {set word, binding word}
        Map<Integer, Integer> arrayStrides = new HashMap<>();
        Map<Long, Integer> offsets = new HashMap<>();
        Map<Long, Integer> matrixStrides = new HashMap<>();
        Map<Integer, int[]> types = new HashMap<>(); // id -> instruction (opcode first)
        Map<Integer, Integer> constants = new HashMap<>();
        List<int[]> variables = new ArrayList<>(); // {result type, id, storage}
        for (int at = 5; at < words.length; ) {
            int count = words[at] >>> 16;
            int op = words[at] & 0xffff;
            if (count == 0) {
                throw new IllegalArgumentException("Malformed SPIR-V");
            }
            switch (op) {
                case OP_NAME -> names.put(words[at + 1], string(at + 2, count - 2));
                case OP_MEMBER_NAME -> memberNames.put(key(words[at + 1], words[at + 2]), string(at + 3, count - 3));
                case OP_EXECUTION_MODE -> {
                    if (words[at + 2] == MODE_LOCAL_SIZE) {
                        System.arraycopy(words, at + 3, localSize, 0, 3);
                    }
                }
                case OP_DECORATE -> {
                    if (words[at + 2] == DECORATION_BUFFER_BLOCK) {
                        bufferBlocks.add(words[at + 1]);
                    }
                    int target = words[at + 1];
                    int decoration = words[at + 2];
                    if (decoration == DECORATION_DESCRIPTOR_SET || decoration == DECORATION_BINDING) {
                        int[] w = decorationWords.computeIfAbsent(target, t -> new int[]{-1, -1});
                        w[decoration == DECORATION_DESCRIPTOR_SET ? 0 : 1] = at + 3;
                    } else if (decoration == DECORATION_ARRAY_STRIDE) {
                        arrayStrides.put(target, words[at + 3]);
                    }
                }
                case OP_MEMBER_DECORATE -> {
                    if (words[at + 3] == DECORATION_OFFSET) {
                        offsets.put(key(words[at + 1], words[at + 2]), words[at + 4]);
                    } else if (words[at + 3] == DECORATION_MATRIX_STRIDE) {
                        matrixStrides.put(key(words[at + 1], words[at + 2]), words[at + 4]);
                    }
                }
                case OP_TYPE_BOOL, OP_TYPE_INT, OP_TYPE_FLOAT, OP_TYPE_VECTOR, OP_TYPE_MATRIX, OP_TYPE_IMAGE,
                     OP_TYPE_SAMPLED_IMAGE, OP_TYPE_ARRAY, OP_TYPE_STRUCT, OP_TYPE_POINTER -> {
                    int[] instruction = new int[count];
                    instruction[0] = op;
                    System.arraycopy(words, at + 1, instruction, 1, count - 1);
                    types.put(words[at + 1], instruction);
                }
                case OP_CONSTANT -> constants.put(words[at + 2], words[at + 3]);
                case OP_VARIABLE -> variables.add(new int[]{words[at + 1], words[at + 2], words[at + 3]});
                default -> {
                }
            }
            at += count;
        }
        int blockSize = 0;
        for (int[] variable : variables) {
            int[] pointer = types.get(variable[0]);
            if (pointer == null || pointer[0] != OP_TYPE_POINTER) {
                continue;
            }
            int pointee = pointer[3];
            int[] type = types.get(pointee);
            String name = names.getOrDefault(variable[1], "");
            int[] bindingAt = decorationWords.get(variable[1]);
            if (variable[2] == STORAGE_UNIFORM && type != null && type[0] == OP_TYPE_STRUCT
                    && DEFAULT_BLOCK.equals(names.get(pointee))) {
                for (int m = 0; m < type.length - 2; m++) {
                    long k = key(pointee, m);
                    String memberName = memberNames.get(k);
                    Member member = member(memberName, offsets.getOrDefault(k, 0), matrixStrides.getOrDefault(k, 16),
                            type[2 + m], types, constants, arrayStrides);
                    uniforms.put(memberName, member);
                    blockSize = Math.max(blockSize, member.offset + size(member));
                }
                if (bindingAt != null) {
                    bindingWords.put("", bindingAt);
                }
            } else if (variable[2] == STORAGE_UNIFORM && bufferBlocks.contains(pointee) && bindingAt != null && bindingAt[1] >= 0
                    && (bindingAt[0] < 0 || words[bindingAt[0]] != OWN_SET)) {
                buffers.add(words[bindingAt[1]]);
                bindingWords.put(buffer(words[bindingAt[1]]), bindingAt);
            } else if (variable[2] == STORAGE_UNIFORM_CONSTANT && type != null && type[0] == OP_TYPE_IMAGE && type[7] == STORAGE_IMAGE) {
                images.add(new StorageImage(name, type[3] == 3 ? 4 : type[3] + 1));
                if (bindingAt != null) {
                    bindingWords.put(name, bindingAt);
                }
            } else if (variable[2] == STORAGE_UNIFORM_CONSTANT && type != null && type[0] == OP_TYPE_SAMPLED_IMAGE) {
                int[] image = types.get(type[2]);
                int dim = image[3];
                samplers.add(new Sampler(name, dim == 3 ? 4 : dim + 1, image[4] == 1));
                if (bindingAt != null) {
                    bindingWords.put(name, bindingAt);
                }
            }
        }
        uniformBlockSize = (blockSize + 15) & ~15;
    }

    /** A copy of the code with these variables (by name; "" for the loose uniforms' block) at {set, binding}. */
    public byte[] withBindings(Map<String, int[]> bindings) {
        int[] patched = words.clone();
        for (Map.Entry<String, int[]> entry : bindings.entrySet()) {
            int[] at = bindingWords.get(entry.getKey());
            if (at == null) {
                continue;
            }
            if (at[0] >= 0) {
                patched[at[0]] = entry.getValue()[0];
            }
            if (at[1] >= 0) {
                patched[at[1]] = entry.getValue()[1];
            }
        }
        ByteBuffer out = ByteBuffer.allocate(patched.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        out.asIntBuffer().put(patched);
        return out.array();
    }

    private static Member member(String name, int offset, int matrixStride, int typeId, Map<Integer, int[]> types,
                                 Map<Integer, Integer> constants, Map<Integer, Integer> arrayStrides) {
        int arrayLength = 0;
        int arrayStride = 0;
        int[] type = types.get(typeId);
        if (type[0] == OP_TYPE_ARRAY) {
            arrayLength = constants.getOrDefault(type[3], 1);
            arrayStride = arrayStrides.getOrDefault(typeId, 16);
            typeId = type[2];
            type = types.get(typeId);
        }
        int columns = 1;
        if (type[0] == OP_TYPE_MATRIX) {
            columns = type[3];
            type = types.get(type[2]);
        }
        int components = 1;
        if (type[0] == OP_TYPE_VECTOR) {
            components = type[3];
            type = types.get(type[2]);
        }
        int scalar = switch (type[0]) {
            case OP_TYPE_FLOAT -> FLOAT;
            case OP_TYPE_INT -> type[3] != 0 ? INT : UINT;
            case OP_TYPE_BOOL -> BOOL;
            default -> throw new IllegalArgumentException("Uniform " + name + " has a type the renderer can't fill");
        };
        return new Member(name, offset, scalar, components, columns, columns > 1 ? matrixStride : 0, arrayLength, arrayStride);
    }

    private static int size(Member m) {
        int one = m.columns > 1 ? m.columns * m.matrixStride : m.components * 4;
        return m.arrayLength > 0 ? m.arrayLength * m.arrayStride : one;
    }

    private String string(int at, int length) {
        byte[] bytes = new byte[length * 4];
        int n = 0;
        for (int i = 0; i < length; i++) {
            int w = words[at + i];
            for (int b = 0; b < 4; b++) {
                byte c = (byte) (w >>> (b * 8));
                if (c == 0) {
                    return new String(bytes, 0, n, StandardCharsets.UTF_8);
                }
                bytes[n++] = c;
            }
        }
        return new String(bytes, 0, n, StandardCharsets.UTF_8);
    }

    private static long key(int id, int member) {
        return ((long) id << 32) | (member & 0xffffffffL);
    }

    private static final class IntBufferReader {
        final int[] words;

        IntBufferReader(byte[] code) {
            if (code.length % 4 != 0) {
                throw new IllegalArgumentException("SPIR-V of " + code.length + " bytes");
            }
            words = new int[code.length / 4];
            ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(words);
        }
    }
}
