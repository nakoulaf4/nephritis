package me.nakoulaf4.nephritis.mixin.gale;

import me.nakoulaf4.nephritis.gale.GaleOptimizations;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;
import java.util.function.Predicate;

@Mixin(Level.class)
public abstract class EntityGetterNearestPlayerMixin implements EntityGetter {
    @Override
    public Player getNearestPlayer(double x, double y, double z, double maxDistance, Predicate<Entity> predicate) {
        if (!GaleOptimizations.isEnabled()) {
            return EntityGetter.super.getNearestPlayer(x, y, z, maxDistance, predicate);
        }
        List<? extends Player> players = this.players();
        int size = players.size();
        if (size == 0) {
            return null;
        }
        double best = maxDistance < 0.0D ? Double.MAX_VALUE : maxDistance * maxDistance;
        Player result = null;
        if (predicate == null) {
            for (int i = 0; i < size; i++) {
                Player target = players.get(i);
                double d = target.distanceToSqr(x, y, z);
                if (d < best) {
                    best = d;
                    result = target;
                }
            }
        } else {
            for (int i = 0; i < size; i++) {
                Player target = players.get(i);
                double d = target.distanceToSqr(x, y, z);
                if (d < best && predicate.test(target)) {
                    best = d;
                    result = target;
                }
            }
        }
        return result;
    }
}
