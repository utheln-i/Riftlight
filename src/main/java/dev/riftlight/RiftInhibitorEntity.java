package dev.riftlight;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Render anchor only. The client derives the orbits from world time. */
public final class RiftInhibitorEntity extends BlockEntity {
    public RiftInhibitorEntity(BlockPos pos, BlockState state) {
        super(Riftlight.INHIBITOR_ENTITY.get(), pos, state);
    }
}
