package me.nakoulaf4.nephritis.compat;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ForeignMixinGuard {
    private static final Logger LOGGER = LoggerFactory.getLogger("NephritisMixinPlugin");
    private static final String MIXIN_MERGED_DESC = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";

    private static final String[] SAFE_MIXIN_PREFIXES = {
        "me.nakoulaf4.nephritis.",
        "net.caffeinemc.mods.lithium.",
        "me.jellysquid.mods.lithium.",
        "com.abdelaziz.canary.",
        "ca.spottedleaf.moonrise.",
        "net.neoforged.",
        "net.minecraftforge.",
        "net.fabricmc.",
        "org.embeddedt.modernfix.",
        "malte0811.ferritecore.",
        "me.lucko.spark.",
        "com.ishland.c2me.",
        "com.ishland.vmp.",
        "com.axalotl.async.",
        "com.hariporter.",
        "me.hariporter.",
        "net.harientity.",
        "com.harientity.",
        "com.harimt.",
        "dev.harientity.",
        "net.jmt.mcmt.",
        "com.wiyuka.",
        "org.spongepowered."
    };

    private static volatile String foreignCubeCollisionMod;
    private static volatile String foreignFluidSkipMod;
    private static volatile String foreignPushEntitiesMod;

    private ForeignMixinGuard() {}

    public static String cubeCollisionForeignMod() {
        return foreignCubeCollisionMod;
    }

    public static String fluidSkipForeignMod() {
        return foreignFluidSkipMod;
    }

    public static String pushEntitiesForeignMod() {
        return foreignPushEntitiesMod;
    }

    public static void checkCubeCollision(ClassNode targetClass) {
        String foreign = findForeignMixinByHookToken(targetClass, "$nephritis$fastCubeCollide");
        if (foreign != null) {
            foreignCubeCollisionMod = foreign;
        }
    }

    public static void checkFluidSkip(ClassNode targetClass) {
        String foreign = findForeignMixinByHookToken(targetClass, "$nephritis$skip");
        if (foreign != null) {
            foreignFluidSkipMod = foreign;
        }
    }

    public static void checkPushEntities(ClassNode targetClass) {
        String foreign = findForeignMixinByHookToken(targetClass, "$nephritis$batchCramming");
        if (foreign != null) {
            foreignPushEntitiesMod = foreign;
        }
    }

    public static String findForeignMixinByHookToken(ClassNode targetClass, String hookToken) {
        if (targetClass == null || targetClass.methods == null) return null;
        Map<String, String> mergedOwner = new HashMap<>();
        for (MethodNode mn : targetClass.methods) {
            String owner = mergedMixinOwner(mn);
            if (owner != null) {
                mergedOwner.put(mn.name + mn.desc, owner);
            }
        }
        if (mergedOwner.isEmpty()) return null;

        for (MethodNode mn : targetClass.methods) {
            if (!containsHookToken(mn, targetClass.name, hookToken)) continue;

            String directOwner = mergedOwner.get(mn.name + mn.desc);
            if (directOwner != null && !isSafeMixin(directOwner)) {
                LOGGER.debug("ForeignMixinGuard: foreign @Overwrite {} detected on {}.{}{}",
                    directOwner, targetClass.name, mn.name, mn.desc);
                return directOwner;
            }
            for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && targetClass.name.equals(call.owner)) {
                    String calleeOwner = mergedOwner.get(call.name + call.desc);
                    if (calleeOwner != null && !isSafeMixin(calleeOwner)) {
                        LOGGER.debug("ForeignMixinGuard: foreign mixin {} detected on {}.{}{}",
                            calleeOwner, targetClass.name, mn.name, mn.desc);
                        return calleeOwner;
                    }
                }
            }
        }
        return null;
    }

    private static boolean containsHookToken(MethodNode mn, String ownerName, String token) {
        if (mn.instructions == null) return false;
        for (AbstractInsnNode insn = mn.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode call && ownerName.equals(call.owner)
                && call.name != null && call.name.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static String mergedMixinOwner(MethodNode mn) {
        List<AnnotationNode> anns = mn.invisibleAnnotations;
        if (anns != null) {
            String s = extractMixinAttr(anns);
            if (s != null) return s;
        }
        List<AnnotationNode> vis = mn.visibleAnnotations;
        return vis != null ? extractMixinAttr(vis) : null;
    }

    private static String extractMixinAttr(List<AnnotationNode> anns) {
        for (AnnotationNode ann : anns) {
            if (MIXIN_MERGED_DESC.equals(ann.desc) && ann.values != null) {
                for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                    if ("mixin".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof String s) {
                        return s;
                    }
                }
            }
        }
        return null;
    }

    private static boolean isSafeMixin(String mixinClass) {
        for (String prefix : SAFE_MIXIN_PREFIXES) {
            if (mixinClass.startsWith(prefix)) return true;
        }
        return false;
    }
}
