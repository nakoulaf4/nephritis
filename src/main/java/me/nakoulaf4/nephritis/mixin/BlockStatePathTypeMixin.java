package me.nakoulaf4.nephritis.mixin;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;

//? if >=1.21.1 {
/*import me.nakoulaf4.nephritis.pathfinding.PathTypeFastAccess;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStatePathTypeMixin implements PathTypeFastAccess.BlockStatePathTypeAccess {
    @Unique
    private volatile int nephritis$pathEpoch;

    @Unique
    private volatile byte nephritis$pathType;

    @Override
    public byte nephritis$getCachedPathType(int epoch) {
        return this.nephritis$pathEpoch == epoch ? this.nephritis$pathType : 0;
    }

    @Override
    public void nephritis$setCachedPathType(int epoch, byte value) {
        this.nephritis$pathType = value;
        this.nephritis$pathEpoch = epoch;
    }
}
*///? } else {
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStatePathTypeMixin {
}
//? }
