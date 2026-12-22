package dev.lich.ichor.v1_7_10.chunk;

import net.minecraft.block.Block;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Forge's {@code Block.canRenderInPass}: Forge's {@code WorldRenderer.updateRenderer} draws a block in a pass when it
 * says yes, not only in its {@code getRenderBlockPass}, which lets a block draw in both passes (Tinkers' tanks: the
 * liquid in the opaque pass, the window in the translucent one). Most blocks that override it also keep the pass
 * where their renderer or {@code getIcon} reads it (a static, or a field of the shared block), so the call and the
 * draw must come one right after the other on the same thread. Such a block is drawn on the main thread
 * ({@link #STATEFUL}), which asks it in each pass before drawing it, as Forge does. One whose override only computes
 * its answer ({@link #PURE}, as Thaumcraft's taint fibres) is asked on the builder thread.
 */
final class RenderPasses {
    /** Block's own: the block draws in its {@code getRenderBlockPass} only (and always without Forge). */
    static final int NONE = 0;
    /** An override that changes nothing: any thread may ask it. */
    static final int PURE = 1;
    /** An override that may keep the pass somewhere: asked on the main thread just before the block is drawn. */
    static final int STATEFUL = 2;

    private static final String NAME = "canRenderInPass";
    private static final MethodHandle CAN_RENDER_IN_PASS = find();
    private static final ClassValue<Integer> KINDS = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            if (CAN_RENDER_IN_PASS == null) {
                return NONE;
            }
            Class<?> owner;
            try {
                owner = type.getMethod(NAME, int.class).getDeclaringClass();
            } catch (NoSuchMethodException e) {
                return NONE;
            }
            return owner == Block.class ? NONE : pure(owner) ? PURE : STATEFUL;
        }
    };

    private RenderPasses() {
    }

    /** {@link #NONE}, {@link #PURE} or {@link #STATEFUL} for a block's class. */
    static int kind(Block block) {
        return KINDS.get(block.getClass());
    }

    /** {@code block.canRenderInPass(pass)}; for a block of kind {@link #NONE}, whether it's its pass. */
    static boolean canRenderInPass(Block block, int pass) {
        if (CAN_RENDER_IN_PASS == null) {
            return block.getRenderBlockPass() == pass;
        }
        try {
            return (boolean) CAN_RENDER_IN_PASS.invokeExact(block, pass);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private static MethodHandle find() {
        try {
            return MethodHandles.publicLookup().findVirtual(Block.class, NAME, MethodType.methodType(boolean.class, int.class));
        } catch (NoSuchMethodException | IllegalAccessException e) {
            // No Forge.
            return null;
        }
    }

    /**
     * Whether the override in {@code owner} only reads: no field or array written, no method called, nothing made. Read
     * from the class file as the class loader has it (before transformers, which don't touch these methods in practice).
     */
    private static boolean pure(Class<?> owner) {
        ClassLoader loader = owner.getClassLoader();
        if (loader == null) {
            return false;
        }
        try (InputStream in = loader.getResourceAsStream(owner.getName().replace('.', '/') + ".class")) {
            if (in == null) {
                return false;
            }
            boolean[] found = {false};
            boolean[] writes = {false};
            new ClassReader(in.readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                    if (!method.equals(NAME) || !descriptor.equals("(I)Z")) {
                        return null;
                    }
                    found[0] = true;
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitFieldInsn(int opcode, String fieldOwner, String field, String fieldDescriptor) {
                            if (opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC) {
                                writes[0] = true;
                            }
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String methodOwner, String called, String calledDescriptor, boolean isInterface) {
                            writes[0] = true;
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String called, String calledDescriptor, org.objectweb.asm.Handle bootstrap,
                                Object... arguments) {
                            writes[0] = true;
                        }

                        @Override
                        public void visitTypeInsn(int opcode, String type) {
                            if (opcode == Opcodes.NEW || opcode == Opcodes.ANEWARRAY) {
                                writes[0] = true;
                            }
                        }

                        @Override
                        public void visitInsn(int opcode) {
                            if (opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE || opcode == Opcodes.MONITORENTER) {
                                writes[0] = true;
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return found[0] && !writes[0];
        } catch (Exception e) {
            return false;
        }
    }
}
