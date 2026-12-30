package me.nakoulaf4.nephritis.mixin;

import it.unimi.dsi.fastutil.ints.IntSet;
import me.nakoulaf4.nephritis.entity.SensingCache;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLog;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import me.nakoulaf4.nephritis.world.ServerTickClock;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.sensing.Sensing;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Sensing.class, priority = 900)
public abstract class SensingCacheMixin {
    private static final double MAX_MOVE_SQR = 0.04D;

    @Shadow @Final private Mob mob;
    @Shadow @Final private IntSet seen;
    @Shadow @Final private IntSet unseen;

    @Unique private int nephritis$targetId = Integer.MIN_VALUE;
    @Unique private boolean nephritis$result;
    @Unique private long nephritis$tick = Long.MIN_VALUE;
    @Unique private long nephritis$logHead;
    @Unique private double nephritis$mx;
    @Unique private double nephritis$my;
    @Unique private double nephritis$mz;
    @Unique private double nephritis$tx;
    @Unique private double nephritis$ty;
    @Unique private double nephritis$tz;
    @Unique private boolean nephritis$servedFromCache;
    @Unique private int nephritis$tickSeenId = Integer.MIN_VALUE;
    @Unique private int nephritis$tickUnseenId = Integer.MIN_VALUE;

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void nephritis$fastTickClear(CallbackInfo ci) {
        this.nephritis$tickSeenId = Integer.MIN_VALUE;
        this.nephritis$tickUnseenId = Integer.MIN_VALUE;
        if (!this.seen.isEmpty()) this.seen.clear();
        if (!this.unseen.isEmpty()) this.unseen.clear();
        ci.cancel();
    }

    @Inject(
        method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void nephritis$checkCachedLos(Entity target, CallbackInfoReturnable<Boolean> cir) {
        nephritis$servedFromCache = false;
        if (target == null) return;
        int id = target.getId();
        if (id == this.nephritis$tickSeenId) {
            nephritis$servedFromCache = true;
            cir.setReturnValue(true);
            return;
        }
        if (id == this.nephritis$tickUnseenId) {
            nephritis$servedFromCache = true;
            cir.setReturnValue(false);
            return;
        }
        if ((!this.seen.isEmpty() && this.seen.contains(id)) || (!this.unseen.isEmpty() && this.unseen.contains(id))) {
            nephritis$servedFromCache = true;
            return;
        }
        if (!SensingCache.isEnabled()) return;
        int ttl = SensingCache.getTtlTicks();
        Level level = this.mob.level();
        if (!level.isClientSide() && target.level() == level && ttl > 0 && id == nephritis$targetId) {
            long now = ServerTickClock.gameTime(level);
            if (now >= nephritis$tick && now - nephritis$tick <= ttl) {
                double mx = this.mob.getX();
                double my = this.mob.getEyeY();
                double mz = this.mob.getZ();
                double dmx = mx - nephritis$mx;
                double dmy = my - nephritis$my;
                double dmz = mz - nephritis$mz;
                if (dmx * dmx + dmy * dmy + dmz * dmz <= MAX_MOVE_SQR) {
                    double tx = target.getX();
                    double ty = target.getEyeY();
                    double tz = target.getZ();
                    double dtx = tx - nephritis$tx;
                    double dty = ty - nephritis$ty;
                    double dtz = tz - nephritis$tz;
                    if (dtx * dtx + dty * dty + dtz * dtz <= MAX_MOVE_SQR) {
                        ChangeLog log = ((ChangeLogHolder) level).nephritis$pathChangeLog();
                        boolean blockedByEdit = false;
                        if (log.head() != nephritis$logHead) {
                            int minX = Mth.floor(Math.min(mx, tx)) - 1;
                            int minY = Mth.floor(Math.min(my, ty)) - 1;
                            int minZ = Mth.floor(Math.min(mz, tz)) - 1;
                            int maxX = Mth.floor(Math.max(mx, tx)) + 1;
                            int maxY = Mth.floor(Math.max(my, ty)) + 1;
                            int maxZ = Mth.floor(Math.max(mz, tz)) + 1;
                            blockedByEdit = log.anyInBox(nephritis$logHead, minX, minY, minZ, maxX, maxY, maxZ);
                        }
                        if (!blockedByEdit) {
                            nephritis$rememberTick(id, nephritis$result);
                            nephritis$servedFromCache = true;
                            SensingCache.recordHit();
                            cir.setReturnValue(nephritis$result);
                            return;
                        }
                    }
                }
            }
        }
        if (this.nephritis$tickSeenId == Integer.MIN_VALUE && this.nephritis$tickUnseenId == Integer.MIN_VALUE) {
            boolean res = this.mob.hasLineOfSight(target);
            nephritis$rememberTick(id, res);
            if (!level.isClientSide() && target.level() == level) {
                nephritis$targetId = id;
                nephritis$result = res;
                nephritis$tick = ServerTickClock.gameTime(level);
                nephritis$logHead = ((ChangeLogHolder) level).nephritis$pathChangeLog().head();
                nephritis$mx = this.mob.getX();
                nephritis$my = this.mob.getEyeY();
                nephritis$mz = this.mob.getZ();
                nephritis$tx = target.getX();
                nephritis$ty = target.getEyeY();
                nephritis$tz = target.getZ();
                SensingCache.recordMiss();
            }
            nephritis$servedFromCache = true;
            cir.setReturnValue(res);
        }
    }

    @Unique
    private void nephritis$rememberTick(int id, boolean visible) {
        if (visible) {
            if (this.nephritis$tickSeenId == Integer.MIN_VALUE) {
                this.nephritis$tickSeenId = id;
            } else {
                this.seen.add(id);
            }
        } else {
            if (this.nephritis$tickUnseenId == Integer.MIN_VALUE) {
                this.nephritis$tickUnseenId = id;
            } else {
                this.unseen.add(id);
            }
        }
    }

    @Inject(
        method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("RETURN")
    )
    private void nephritis$storeCachedLos(Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (nephritis$servedFromCache || !SensingCache.isEnabled() || target == null) return;
        Level level = this.mob.level();
        if (level.isClientSide() || target.level() != level) return;
        nephritis$targetId = target.getId();
        nephritis$result = cir.getReturnValueZ();
        nephritis$tick = ServerTickClock.gameTime(level);
        nephritis$logHead = ((ChangeLogHolder) level).nephritis$pathChangeLog().head();
        nephritis$mx = this.mob.getX();
        nephritis$my = this.mob.getEyeY();
        nephritis$mz = this.mob.getZ();
        nephritis$tx = target.getX();
        nephritis$ty = target.getEyeY();
        nephritis$tz = target.getZ();
        SensingCache.recordMiss();
    }
}
