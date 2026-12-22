import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;

/** Test JVM only. Use the actual tickServer body, excluding sleep between ticks. */
public final class TickAgent implements ClassFileTransformer {
    public static void premain(String args, Instrumentation instrumentation) {
        instrumentation.addTransformer(new TickAgent());
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
        boolean flush = "io/netty/channel/ChannelOutboundBuffer".equals(name);
        if (!flush && !"net/minecraft/server/MinecraftServer".equals(name)) return null;
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, 0);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String method, String desc,
                                                      String signature, String[] exceptions) {
                MethodVisitor original = super.visitMethod(access, method, desc, signature, exceptions);
                if (flush) {
                    if (!method.equals("addFlush") || !desc.equals("()V")) return original;
                    System.err.println("TickAgent measuring ChannelOutboundBuffer.addFlush");
                    return new MethodVisitor(Opcodes.ASM9, original) {
                        @Override public void visitCode() {
                            super.visitCode();
                            visitMethodInsn(Opcodes.INVOKESTATIC, "lab/TickCounters", "flush", "()V", false);
                        }
                    };
                }
                if (!desc.equals("(Ljava/util/function/BooleanSupplier;)V")
                    || !(method.equals("tickServer") || method.equals("method_3748") || method.equals("a"))) {
                    return original;
                }
                System.err.println("TickAgent measuring " + method);
                return new MethodVisitor(Opcodes.ASM9, original) {
                    @Override public void visitCode() {
                        super.visitCode();
                        visitMethodInsn(Opcodes.INVOKESTATIC, "lab/TickCounters", "begin", "()V", false);
                    }

                    @Override public void visitInsn(int opcode) {
                        if (opcode == Opcodes.RETURN)
                            visitMethodInsn(Opcodes.INVOKESTATIC, "lab/TickCounters", "end", "()V", false);
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
