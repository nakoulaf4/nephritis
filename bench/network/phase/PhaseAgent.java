import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Diagnostic JVM only. Fabric 1.21.1 intermediary names. Never present in timing runs. */
public final class PhaseAgent implements ClassFileTransformer {
    private static final String COUNTERS = "lab/Phases";

    public static void premain(String ignored, Instrumentation agents) {
        agents.addTransformer(new PhaseAgent());
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
        if (name == null) return null;
        String methodName = switch (name) {
            case "net/minecraft/server/MinecraftServer" -> "method_3748";
            case "net/minecraft/class_3218" -> "method_18765";
            case "net/minecraft/class_3898" -> "method_18727";
            case "net/minecraft/class_3215" -> "method_14161";
            case "net/minecraft/class_3242" -> "method_14357";
            case "net/minecraft/class_8608", "net/minecraft/class_6603", "net/minecraft/class_6606",
                 "me/nakoulaf4/nephritis/network/WireLongs" -> "extra";
            case "net/minecraft/class_2535" -> "method_10764";
            case "io/netty/channel/nio/NioEventLoop" -> "wakeup";
            default -> null;
        };
        if (methodName == null) return null;
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String method, String desc,
                                                       String signature, String[] exceptions) {
                MethodVisitor parent = super.visitMethod(access, method, desc, signature, exceptions);
                if (!methodName.equals("extra") && !method.equals(methodName)) return parent;
                int phase = switch (method) {
                    case "method_38589" -> 8;
                    case "method_38591" -> 9;
                    case "<init>" -> switch (name) {
                        case "net/minecraft/class_6603" -> desc.equals("(Lnet/minecraft/class_2818;)V") ? 10 : -1;
                        case "net/minecraft/class_6606" -> desc.startsWith("(Lnet/minecraft/class_1923;") ? 11 : -1;
                        default -> -1;
                    };
                    case "method_52385" -> 12;
                    case "write" -> name.endsWith("WireLongs") ? 13 : -1;
                    case "wakeup" -> 7;
                    case "method_3748" -> 0;
                    case "method_18765" -> 1;
                    case "method_18727" -> 2;
                    case "method_14161" -> 3;
                    case "method_14357" -> 4;
                    case "method_52386" -> 5;
                    case "method_10764" -> desc.equals("(Lnet/minecraft/class_2596;Lnet/minecraft/class_7648;Z)V") ? 6 : -1;
                    default -> -1;
                };
                if (phase < 0) return parent;
                System.err.println("PhaseAgent " + phase + " " + name + "." + method + desc);
                return new MethodVisitor(Opcodes.ASM9, parent) {
                    private void mark(String operation) {
                        super.visitIntInsn(Opcodes.BIPUSH, phase);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, COUNTERS, operation, "(I)V", false);
                    }

                    @Override public void visitCode() {
                        super.visitCode();
                        if (phase == 6) {
                            super.visitVarInsn(Opcodes.ILOAD, 3);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COUNTERS, "send", "(Z)V", false);
                        } else if (phase == 7) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COUNTERS, "wake", "()V", false);
                        } else if (phase != 13) {
                            mark("begin");
                        }
                    }

                    @Override public void visitInsn(int opcode) {
                        if (phase == 13 && opcode == Opcodes.IRETURN) {
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COUNTERS, "packed", "(Z)V", false);
                        } else if ((phase < 6 || phase >= 8 && phase <= 12)
                                && opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN) mark("end");
                        super.visitInsn(opcode);
                    }

                    @Override public void visitMethodInsn(int opcode, String owner, String target, String desc,
                                                           boolean itf) {
                        if (phase == 7 && owner.equals("java/nio/channels/Selector") && target.equals("wakeup"))
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, COUNTERS, "selector", "()V", false);
                        super.visitMethodInsn(opcode, owner, target, desc, itf);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
