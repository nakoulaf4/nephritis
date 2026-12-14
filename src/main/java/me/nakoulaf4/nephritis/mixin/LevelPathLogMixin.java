package me.nakoulaf4.nephritis.mixin;

import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLog;
import me.nakoulaf4.nephritis.pathfinding.jps.ChangeLogHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Level.class)
public abstract class LevelPathLogMixin implements ChangeLogHolder {
    @Unique private final ChangeLog nephritis$pathLog = new ChangeLog();

    @Override
    public ChangeLog nephritis$pathChangeLog() {
        return nephritis$pathLog;
    }
}
