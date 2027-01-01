package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import me.nakoulaf4.nephritis.soa.EntitySoAManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Mob.class)
public abstract class MobDespawnMixin extends LivingEntity {
    @Unique
    private Player nephritis$lastDespawnPlayer;

    protected MobDespawnMixin() {
        super(null, null);
    }

    @Redirect(
        method = "checkDespawn()V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/Entity;D)Lnet/minecraft/world/entity/player/Player;"
        )
    )
    private Player nephritis$cachedDespawnPlayer(Level level, Entity self, double maxDistance) {
        if (!GaleOptimizations.isEnabled()) {
            return level.getNearestPlayer(self, maxDistance);
        }
        if (level.players().isEmpty()) {
            this.nephritis$lastDespawnPlayer = null;
            GaleOptimizations.DESPAWN_FAST_HITS++;
            return null;
        }
        Player cached = this.nephritis$lastDespawnPlayer;
        if (cached != null
            && cached.level() == level
            && cached.isAlive()
            && !cached.isSpectator()) {
            int soft = this.getType().getCategory().getNoDespawnDistance();
            double softSq = (double) soft * (double) soft;
            if (cached.distanceToSqr(this) < softSq) {
                GaleOptimizations.DESPAWN_FAST_HITS++;
                return cached;
            }
        }
        if (EntitySoAManager.hasZeroPlayers(level, self)) {
            this.nephritis$lastDespawnPlayer = null;
            GaleOptimizations.DESPAWN_FAST_HITS++;
            return null;
        }
        Player soaNearest = EntitySoAManager.nearestPlayer(level, self, maxDistance);
        if (soaNearest != null) {
            this.nephritis$lastDespawnPlayer = soaNearest;
            GaleOptimizations.DESPAWN_FAST_HITS++;
            return soaNearest;
        }
        Player nearest = level.getNearestPlayer(self, maxDistance);
        this.nephritis$lastDespawnPlayer = nearest;
        return nearest;
    }
}
