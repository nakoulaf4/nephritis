package me.nakoulaf4.nephritis.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(value = MoveToBlockGoal.class, priority = 900)
public abstract class MoveToBlockGoalMixin {
    @Unique
    private static final Predicate<BlockState> NEPHRITIS$IS_TURTLE_EGG = state -> state.is(Blocks.TURTLE_EGG);

    @Shadow @Final protected PathfinderMob mob;
    @Shadow @Final private int searchRange;
    @Shadow @Final private int verticalSearchRange;
    @Shadow protected int verticalSearchStart;

    @Inject(method = "findNearestBlock()Z", at = @At("HEAD"), cancellable = true)
    private void nephritis$skipAbsentRemoveBlock(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof RemoveBlockGoal)) return;
        if (!(this.mob.level() instanceof ServerLevel level)) return;
        Block target = ((RemoveBlockGoalAccessor) this).nephritis$getBlockToRemove();
        if (target == null) return;

        Predicate<BlockState> pred = target == Blocks.TURTLE_EGG
            ? NEPHRITIS$IS_TURTLE_EGG
            : state -> state.is(target);

        BlockPos origin = this.mob.blockPosition();
        int r = this.searchRange;
        int vr = this.verticalSearchRange;
        int minCx = (origin.getX() - r) >> 4;
        int maxCx = (origin.getX() + r) >> 4;
        int minCz = (origin.getZ() - r) >> 4;
        int maxCz = (origin.getZ() + r) >> 4;
        int baseY = origin.getY() + this.verticalSearchStart;
        int minSection = level.getSectionIndex(baseY - vr);
        int maxSection = level.getSectionIndex(baseY + vr);
        int sectionCount = level.getSectionsCount();
        if (maxSection < 0 || minSection >= sectionCount) {
            cir.setReturnValue(false);
            return;
        }
        if (minSection < 0) minSection = 0;
        if (maxSection >= sectionCount) maxSection = sectionCount - 1;

        for (int cz = minCz; cz <= maxCz; cz++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int si = minSection; si <= maxSection; si++) {
                    LevelChunkSection section = sections[si];
                    if (section != null && !section.hasOnlyAir() && section.maybeHas(pred)) {
                        return;
                    }
                }
            }
        }
        cir.setReturnValue(false);
    }
}
