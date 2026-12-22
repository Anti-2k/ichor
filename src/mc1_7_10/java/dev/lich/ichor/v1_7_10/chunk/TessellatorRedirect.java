package dev.lich.ichor.v1_7_10.chunk;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.charset.StandardCharsets;

/**
 * Makes every read of {@code Tessellator.instance} (SRG {@code field_78398_a}) a call to {@link Tessellators#current},
 * in every class but the Tessellator and {@link Tessellators} themselves, so the game's block renderers draw into the Tessellator of whichever
 * thread runs them. Registered by {@link dev.lich.ichor.v1_7_10.PreLaunch} on 1.7.10, after Mixin and Forge.
 */
public final class TessellatorRedirect implements IClassTransformer {
    private static final String OWNER = "net/minecraft/client/renderer/Tessellator";
    private static final String FIELD = "field_78398_a";
    private static final byte[] NEEDLE = FIELD.getBytes(StandardCharsets.UTF_8);
    private static final String TARGET = "dev/lich/ichor/v1_7_10/chunk/Tessellators";

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || transformedName == null || transformedName.equals("net.minecraft.client.renderer.Tessellator")
                || transformedName.startsWith("dev.lich.ichor.v1_7_10.chunk.Tessellators") || !contains(bytes)) {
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
                        if (opcode == Opcodes.GETSTATIC && owner.equals(OWNER) && field.equals(FIELD)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, "current", "()L" + OWNER + ";", false);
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

    private static boolean contains(byte[] bytes) {
        outer:
        for (int i = 0; i <= bytes.length - NEEDLE.length; i++) {
            for (int j = 0; j < NEEDLE.length; j++) {
                if (bytes[i + j] != NEEDLE[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
