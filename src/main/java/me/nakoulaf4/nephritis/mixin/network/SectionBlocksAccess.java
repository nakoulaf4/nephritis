package me.nakoulaf4.nephritis.mixin.network;

import me.nakoulaf4.nephritis.network.BlockCoalescer;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ClientboundSectionBlocksUpdatePacket.class)
public abstract class SectionBlocksAccess implements BlockCoalescer.SectionAccess {
    @Shadow @Final private SectionPos sectionPos;
    @Shadow @Final private short[] positions;
    @Shadow @Final private BlockState[] states;

    @Override public SectionPos nephritis$sectionPos() { return sectionPos; }
    @Override public short[] nephritis$positions() { return positions; }
    @Override public BlockState[] nephritis$states() { return states; }
}
