package dev.lich.ichor;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Sends the game's OpenGL calls to {@code dev.lich.ichor.gl.GL}. It runs after Lich's compat pass, so the
 * calls it sees name LWJGL 3's classes ({@code org/lwjgl/opengl/GL11}) or Lich's LWJGL 2 mirrors
 * ({@code dev/lich/compat/lwjgl2/opengl/Lwjgl2GL11}); a call goes to the method of {@code GL} with the same name
 * and descriptor. A call to an OpenGL function {@code GL} doesn't have is replaced by a report and a zero
 * result, since a real OpenGL call without a context would end the JVM. GLU's matrix helpers and
 * {@code gluBuild2DMipmaps} are redirected too (LWJGL's call OpenGL themselves); GLU's functions that call OpenGL
 * and {@code GL} doesn't have are reported like OpenGL's, and GLU's other functions are plain Java and stay.
 *
 * <p>It also turns off Forge's loading screen, which draws from a second thread while the game thread uploads
 * textures: the renderer has one thread. And the main menu reads {@code ContextCapabilities.OpenGL20} as true, so
 * it doesn't warn of an old graphics card that will soon need OpenGL 2.0: the renderer reports 1.4 everywhere else
 * (with the ARB shader extensions), as mods that see 2.0 would use GL20's functions beyond what it has. {@code OpenGlHelper} reads OpenGL 3.0 and the
 * framebuffer object extensions as false: the renderer has EXT_framebuffer_object for mods that draw images with it,
 * but with it the game would draw the whole frame into one and copy that to the window, without MSAA.
 *
 * <p>Mods' classes read {@code OpenGlHelper.shadersSupported} as {@code Programs.supported()}: the renderer runs
 * their GLSL programs ({@code gl.Programs}). The game's own flag stays false (it also needs the framebuffer objects
 * above), and so does what classes that use vanilla's post-processing ({@code ShaderGroup}, as Thaumcraft's) read.
 *
 * <p>The mod's own game patches ({@code dev.lich.ichor.patch} and the per-version packages) call OpenGL the way the
 * game does and are redirected like it; the renderer's own classes are left alone. Lich's LWJGL 2 compat pass skips
 * every {@code dev.lich.} class, so those patches only make calls that are the same in LWJGL 2 and 3.
 */
public final class GlRedirect implements IClassTransformer {
    private static final String TARGET = "dev/lich/ichor/gl/GL";
    private static final String UNSUPPORTED = "dev/lich/ichor/Unsupported";
    private static final String OPENGL = "org/lwjgl/opengl/";
    private static final String MIRRORS = "dev/lich/compat/lwjgl2/opengl/";
    private static final String GLU = "org/lwjgl/util/glu/";
    /** GLU's static functions that call OpenGL themselves in LWJGL (the others are plain Java). */
    private static final Set<String> GLU_CALLS_GL = Set.of("gluPerspective", "gluLookAt", "gluOrtho2D", "gluPickMatrix",
            "gluBuild2DMipmaps", "gluScaleImage");
    /** LWJGL classes of OpenGL functions (not GL itself, GLCapabilities, Display, callbacks, ...). */
    private static final Pattern FUNCTIONS = Pattern.compile("(GL\\d\\d[A-Z]?|(ARB|EXT|NV|AMD|APPLE|ATI|KHR|INTEL|OES|SGIS|SGIX|IBM|MESA|NVX|OVR|GREMEDY|SUN|WGL|GLX)[A-Za-z0-9_]+)");
    private static final byte[][] NEEDLES = {bytes(OPENGL), bytes(MIRRORS), bytes(GLU)};
    private static final Set<String> SPLASH = Set.of("cpw.mods.fml.client.SplashProgress", "net.minecraftforge.fml.client.SplashProgress");
    private static final String MAIN_MENU = "net.minecraft.client.gui.GuiMainMenu";
    private static final String CAPABILITIES = "org/lwjgl/opengl/ContextCapabilities";
    private static final String OPENGL_HELPER = "net.minecraft.client.renderer.OpenGlHelper";
    /** What OpenGlHelper reads to choose framebuffer objects for the whole frame; it reads them as false. */
    private static final Set<String> FRAMEBUFFER_CAPABILITIES = Set.of("OpenGL30", "GL_ARB_framebuffer_object", "GL_EXT_framebuffer_object");
    private static final String HELPER_CLASS = "net/minecraft/client/renderer/OpenGlHelper";
    /** OpenGlHelper's shadersSupported (SRG name, the same in 1.7.10 and 1.8.9, and MCP's) and its getter. */
    private static final Set<String> SHADERS_FLAG = Set.of("field_148824_g", "shadersSupported");
    private static final Set<String> SHADERS_GETTER = Set.of("func_153193_b", "areShadersSupported");
    private static final byte[][] SHADER_NEEDLES = {bytes("field_148824_g"), bytes("shadersSupported"), bytes("func_153193_b"),
            bytes("areShadersSupported")};
    /** Vanilla's post-processing shaders, which draw through framebuffer objects for the whole frame. */
    private static final byte[] SHADER_GROUP = bytes("net/minecraft/client/shader/ShaderGroup");
    private static final String PROGRAMS = "dev/lich/ichor/gl/Programs";

    /** {@code name + descriptor} of every public static method of {@code GL}. */
    private final Set<String> implemented = new HashSet<>();

    public GlRedirect() {
        try (InputStream in = GlRedirect.class.getResourceAsStream("/" + TARGET + ".class")) {
            if (in == null) {
                throw new IllegalStateException("Missing " + TARGET);
            }
            new ClassReader(in.readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                    if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) == (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) {
                        implemented.add(name + descriptor);
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The mod's game patches, which call OpenGL as game code. */
    private static boolean isPatch(String className) {
        return className.startsWith("dev.lich.ichor.patch.") || className.startsWith("dev.lich.ichor.v1_");
    }

    @Override
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null || transformedName == null || transformedName.startsWith("dev.lich.ichor.") && !isPatch(transformedName)
                || transformedName.startsWith("org.lwjgl.") || transformedName.startsWith("dev.lich.compat.")) {
            return bytes;
        }
        boolean splash = SPLASH.contains(transformedName);
        boolean mainMenu = transformedName.equals(MAIN_MENU);
        boolean helper = transformedName.equals(OPENGL_HELPER);
        boolean shaderFlag = isModClass(transformedName) && containsAny(bytes, SHADER_NEEDLES) && indexOf(bytes, SHADER_GROUP) < 0;
        if (!splash && !mainMenu && !helper && !shaderFlag && !containsAny(bytes, NEEDLES)) {
            return bytes;
        }
        boolean[] flagRead = {false};
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        boolean[] changed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String methodName, String descriptor, String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, methodName, descriptor, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, next) {
                    private Object lastConstant;

                    @Override
                    public void visitLdcInsn(Object value) {
                        lastConstant = value;
                        super.visitLdcInsn(value);
                    }

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String field, String desc) {
                        lastConstant = null;
                        if (mainMenu && opcode == Opcodes.GETFIELD && owner.equals(CAPABILITIES) && field.equals("OpenGL20")) {
                            super.visitInsn(Opcodes.POP);
                            super.visitInsn(Opcodes.ICONST_1);
                            changed[0] = true;
                            return;
                        }
                        if (shaderFlag && opcode == Opcodes.GETSTATIC && owner.equals(HELPER_CLASS) && SHADERS_FLAG.contains(field)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, PROGRAMS, "supported", "()Z", false);
                            changed[0] = flagRead[0] = true;
                            return;
                        }
                        if (helper && opcode == Opcodes.GETFIELD && owner.equals(CAPABILITIES) && FRAMEBUFFER_CAPABILITIES.contains(field)) {
                            super.visitInsn(Opcodes.POP);
                            super.visitInsn(Opcodes.ICONST_0);
                            changed[0] = true;
                            return;
                        }
                        super.visitFieldInsn(opcode, owner, field, desc);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String member, String desc, boolean isInterface) {
                        Object constant = lastConstant;
                        lastConstant = null;
                        if (splash && opcode == Opcodes.INVOKESTATIC && member.equals("getBool") && "enabled".equals(constant)
                                && desc.equals("(Ljava/lang/String;Z)Z")) {
                            super.visitMethodInsn(opcode, owner, member, desc, isInterface);
                            super.visitInsn(Opcodes.POP);
                            super.visitInsn(Opcodes.ICONST_0);
                            changed[0] = true;
                            return;
                        }
                        if (shaderFlag && opcode == Opcodes.INVOKESTATIC && owner.equals(HELPER_CLASS) && SHADERS_GETTER.contains(member)
                                && desc.equals("()Z")) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, PROGRAMS, "supported", "()Z", false);
                            changed[0] = flagRead[0] = true;
                            return;
                        }
                        if (opcode != Opcodes.INVOKESTATIC || !redirects(owner)) {
                            super.visitMethodInsn(opcode, owner, member, desc, isInterface);
                            return;
                        }
                        changed[0] = true;
                        if (implemented.contains(member + desc)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, TARGET, member, desc, false);
                        } else if (owner.startsWith(GLU) && !GLU_CALLS_GL.contains(member)) {
                            super.visitMethodInsn(opcode, owner, member, desc, isInterface);
                        } else {
                            stub(owner, member, desc);
                        }
                    }

                    /** Drops the arguments, reports the function, and leaves the zero of its return type. */
                    private void stub(String owner, String member, String desc) {
                        Type[] arguments = Type.getArgumentTypes(desc);
                        for (int i = arguments.length - 1; i >= 0; i--) {
                            super.visitInsn(arguments[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
                        }
                        super.visitLdcInsn(owner.substring(owner.lastIndexOf('/') + 1) + "." + member + desc);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, UNSUPPORTED, "call", "(Ljava/lang/String;)V", false);
                        switch (Type.getReturnType(desc).getSort()) {
                            case Type.VOID -> {
                            }
                            case Type.LONG -> super.visitInsn(Opcodes.LCONST_0);
                            case Type.FLOAT -> super.visitInsn(Opcodes.FCONST_0);
                            case Type.DOUBLE -> super.visitInsn(Opcodes.DCONST_0);
                            case Type.OBJECT, Type.ARRAY -> super.visitInsn(Opcodes.ACONST_NULL);
                            default -> super.visitInsn(Opcodes.ICONST_0);
                        }
                    }
                };
            }
        }, 0);
        if (splash && changed[0]) {
            Unsupported.LOG.info("Ichor: Forge's loading screen is off (it draws from a second thread)");
        }
        if (flagRead[0]) {
            Unsupported.LOG.info("Ichor: {} asks the renderer whether it runs GLSL shaders", transformedName);
        }
        if (mainMenu && changed[0]) {
            Unsupported.LOG.info("Ichor: the main menu doesn't warn of an old graphics card (OpenGL 1.4 is what the game needs)");
        }
        return changed[0] ? writer.toByteArray() : bytes;
    }

    static boolean redirects(String owner) {
        String simple;
        if (owner.startsWith(OPENGL)) {
            simple = owner.substring(OPENGL.length());
            return simple.indexOf('/') < 0 && !simple.endsWith("Callback") && FUNCTIONS.matcher(simple).matches();
        }
        if (owner.startsWith(MIRRORS)) {
            return owner.indexOf('/', MIRRORS.length()) < 0;
        }
        return owner.equals(GLU + "GLU") || owner.equals(GLU + "Project");
    }

    /** A class of a mod (not the game's, Forge's, or Lich's). */
    private static boolean isModClass(String className) {
        return !className.startsWith("net.minecraft.") && !className.startsWith("net.minecraftforge.")
                && !className.startsWith("cpw.mods.") && !className.startsWith("dev.lich.");
    }

    private static boolean containsAny(byte[] bytes, byte[][] needles) {
        for (byte[] needle : needles) {
            if (indexOf(bytes, needle) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        byte first = needle[0];
        int last = haystack.length - needle.length;
        outer:
        for (int i = 0; i <= last; i++) {
            if (haystack[i] != first) {
                continue;
            }
            for (int j = 1; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
