package me.nakoulaf4.nephritis.world;

import me.nakoulaf4.nephritis.explosion.ExplosionColliderMap;
import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.lang.reflect.Method;
import java.util.function.Predicate;

public final class SectionBlockMeta {
    public static final byte META_UNKNOWN = 0;
    public static final byte META_NONE = 1;
    public static final byte META_PRESENT = 2;

    private static final String ENTITY_INSIDE_NAME = resolveEntityInsideName();
    private static final Class<?>[] ENTITY_INSIDE_PARAMS = resolveEntityInsideParams();
    private static final boolean INSIDE_SKIP_ENABLED = ENTITY_INSIDE_NAME != null && ENTITY_INSIDE_PARAMS != null;

    private static final ClassValue<Boolean> BLOCK_HAS_ENTITY_INSIDE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> cls) {
            if (!INSIDE_SKIP_ENABLED) return true;
            for (Class<?> k = cls; k != null && k != BlockBehaviour.class; k = k.getSuperclass()) {
                for (Method m : k.getDeclaredMethods()) {
                    if (m.getName().equals(ENTITY_INSIDE_NAME) && paramsMatch(m.getParameterTypes(), ENTITY_INSIDE_PARAMS)) {
                        return true;
                    }
                }
            }
            return false;
        }
    };

    private static final ClassValue<Boolean> ENTITY_OVERRIDES_ON_INSIDE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> cls) {
            if (ON_INSIDE_NAME == null) return true;
            for (Class<?> k = cls; k != null && k != Entity.class; k = k.getSuperclass()) {
                for (Method m : k.getDeclaredMethods()) {
                    if (m.getName().equals(ON_INSIDE_NAME) && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == BlockState.class) {
                        return true;
                    }
                }
            }
            return false;
        }
    };

    private static final String ON_INSIDE_NAME = resolveOnInsideBlockName();

    public static final Predicate<BlockState> HAS_INSIDE_EFFECT = SectionBlockMeta::hasInsideEffect;
    public static final Predicate<BlockState> HAS_FIRE_OR_LAVA = SectionBlockMeta::isFireOrLava;
    public static final Predicate<BlockState> HAS_EXPLOSION_COLLIDER = SectionBlockMeta::isExplosionCollider;

    private SectionBlockMeta() {}

    public static boolean isInsideSkipEnabled() {
        return INSIDE_SKIP_ENABLED && ON_INSIDE_NAME != null;
    }

    public static boolean entityOverridesOnInsideBlock(Entity entity) {
        return ENTITY_OVERRIDES_ON_INSIDE.get(entity.getClass());
    }

    public static boolean hasInsideEffect(BlockState state) {
        if (state == null || state.isAir()) return false;
        if (!state.getFluidState().isEmpty()) return true;
        Block b = state.getBlock();
        return BLOCK_HAS_ENTITY_INSIDE.get(b.getClass());
    }

    public static boolean isFireOrLava(BlockState state) {
        if (state == null || state.isAir()) return false;
        return state.is(Blocks.LAVA) || state.is(BlockTags.FIRE);
    }

    public static boolean isExplosionCollider(BlockState state) {
        if (state == null || state.isAir()) return false;
        return !ExplosionColliderMap.isFreeState(state);
    }

    public static boolean sectionHasNoInsideEffects(LevelChunkSection section) {
        if (section == null || section.hasOnlyAir()) return true;
        if (section instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
            return meta.nephritis$getInsideEffectState() == META_NONE;
        }
        return false;
    }

    public static boolean sectionHasNoFireOrLava(LevelChunkSection section) {
        if (section == null || section.hasOnlyAir()) return true;
        if (section instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
            return meta.nephritis$getFireLavaState() == META_NONE;
        }
        return false;
    }

    public static boolean sectionHasExplosionCollider(LevelChunkSection section) {
        if (section == null || section.hasOnlyAir()) return false;
        if (section instanceof PathTypeFastAccess.SectionPathMetaAccess meta) {
            return meta.nephritis$getColliderState() != META_NONE;
        }
        return section.maybeHas(HAS_EXPLOSION_COLLIDER);
    }

    private static boolean paramsMatch(Class<?>[] a, Class<?>[] b) {
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    private static Method findUniqueEntityInside() {
        Method found = null;
        for (Method m : BlockBehaviour.class.getDeclaredMethods()) {
            if (m.getReturnType() != void.class) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length >= 4 && p[0] == BlockState.class && p[1] == Level.class
                && p[2] == BlockPos.class && p[3] == Entity.class) {
                if (found != null) return null;
                found = m;
            }
        }
        return found;
    }

    private static String resolveEntityInsideName() {
        Method m = findUniqueEntityInside();
        return m != null ? m.getName() : null;
    }

    private static Class<?>[] resolveEntityInsideParams() {
        Method m = findUniqueEntityInside();
        return m != null ? m.getParameterTypes() : null;
    }

    private static String resolveOnInsideBlockName() {
        Method found = null;
        for (Method m : Entity.class.getDeclaredMethods()) {
            if (m.getReturnType() != void.class) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 1 && p[0] == BlockState.class) {
                if (found != null) return null;
                found = m;
            }
        }
        return found != null ? found.getName() : null;
    }
}
