package dev.lich.ichor.v1_7_10.chunk;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Makes every read and write of a block's bounds ({@code Block.minX} to {@code maxZ}, by their SRG names, in whichever
 * class they're named through) a call to {@link BlockBounds}, which gives each chunk builder thread bounds of its own;
 * and filters the reads of the two fields the main thread sets for a moment ({@code BlockStairs}' ray trace flag, the
 * piston head's face) through it. In every class but {@link BlockBounds} itself. Each replacement takes and leaves the
 * same values on the stack as the field instruction did. Registered by {@link dev.lich.ichor.v1_7_10.PreLaunch}
 * on 1.7.10, after Mixin and Forge.
 */
public final class BoundsRedirect implements IClassTransformer {
    private static final String TARGET = "dev/lich/ichor/v1_7_10/chunk/BlockBounds";
    private static final String BLOCK = "net/minecraft/block/Block";
    private static final String ICON = "Lnet/minecraft/util/IIcon;";
    /** SRG name of each bound, and the name of its getter and setter in {@link BlockBounds}. */
    private static final Map<String, String> BOUNDS = Map.of(
            "field_149759_B", "MinX", "field_149760_C", "MinY", "field_149754_D", "MinZ",
            "field_149755_E", "MaxX", "field_149756_F", "MaxY", "field_149757_G", "MaxZ");
    private static final String STAIR_RAY_TRACE = "field_150152_N";
    private static final String PISTON_FACE = "field_150088_a";
    private static final byte[][] NEEDLES = {bytes("field_1497"), bytes(STAIR_RAY_TRACE), bytes(PISTON_FACE)};

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || transformedName == null || transformedName.equals("dev.lich.ichor.v1_7_10.chunk.BlockBounds")
                || !contains(bytes)) {
            return bytes;
        }
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        boolean[] changed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, method, descriptor, signature, exceptions)) {
                    @Override
                    public void visitFieldInsn(int opcode, String owner, String field, String fieldDescriptor) {
                        String bound = fieldDescriptor.equals("D") ? BOUNDS.get(field) : null;
                        if (bound != null && opcode == Opcodes.GETFIELD) {
                            // Block (or a subclass) -> double, as GETFIELD.
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, Character.toLowerCase(bound.charAt(0)) + bound.substring(1),
                                    "(L" + BLOCK + ";)D", false);
                            changed[0] = true;
                        } else if (bound != null && opcode == Opcodes.PUTFIELD) {
                            // Block, double -> nothing, as PUTFIELD.
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "set" + bound, "(L" + BLOCK + ";D)V", false);
                            changed[0] = true;
                        } else if (opcode == Opcodes.GETFIELD && field.equals(STAIR_RAY_TRACE) && fieldDescriptor.equals("Z")) {
                            super.visitFieldInsn(opcode, owner, field, fieldDescriptor);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "stairRayTrace", "(Z)Z", false);
                            changed[0] = true;
                        } else if (opcode == Opcodes.GETFIELD && field.equals(PISTON_FACE) && fieldDescriptor.equals(ICON)) {
                            super.visitFieldInsn(opcode, owner, field, fieldDescriptor);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "pistonFace", "(" + ICON + ")" + ICON, false);
                            changed[0] = true;
                        } else {
                            super.visitFieldInsn(opcode, owner, field, fieldDescriptor);
                        }
                    }
                };
            }
        }, 0);
        return changed[0] ? writer.toByteArray() : bytes;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static boolean contains(byte[] bytes) {
        for (byte[] needle : NEEDLES) {
            outer:
            for (int i = 0; i <= bytes.length - needle.length; i++) {
                for (int j = 0; j < needle.length; j++) {
                    if (bytes[i + j] != needle[j]) {
                        continue outer;
                    }
                }
                return true;
            }
        }
        return false;
    }
}
