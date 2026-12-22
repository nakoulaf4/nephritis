import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Timestamp entity movement packet construction on the 1.21.1 Fabric test server. */
public final class MovementAgent implements ClassFileTransformer {
    public static void install(Instrumentation agents) {
        agents.addTransformer(new MovementAgent());
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
        boolean move = "net/minecraft/class_2684".equals(name);
        if (!move && !"net/minecraft/class_2777".equals(name)) return null;
        String constructor = move ? "(ISSSBBZZZ)V" : "(Lnet/minecraft/class_1297;)V";
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String method, String desc,
                                                       String signature, String[] exceptions) {
                MethodVisitor parent = super.visitMethod(access, method, desc, signature, exceptions);
                if (!"<init>".equals(method) || !constructor.equals(desc)) return parent;
                System.err.println("MovementAgent " + name + desc);
                return new MethodVisitor(Opcodes.ASM9, parent) {
                    @Override public void visitInsn(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitFieldInsn(Opcodes.GETFIELD, name, move ? "field_12310" : "field_12705", "I");
                            super.visitVarInsn(Opcodes.ALOAD, 0);
                            super.visitFieldInsn(Opcodes.GETFIELD, name, move ? "field_12312" : "field_12707", "B");
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, "lab/Arrivals", "capture", "(IB)V", false);
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
