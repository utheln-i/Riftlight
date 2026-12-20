package dev.riftlight;

import com.mojang.serialization.MapCodec;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;

/** A passive ward. No ticking block entities and no scanning or loading neighbouring terrain. */
@EventBusSubscriber(modid = Riftlight.ID)
public final class RiftInhibitorBlock extends Block implements EntityBlock {
    public static final MapCodec<RiftInhibitorBlock> CODEC = simpleCodec(RiftInhibitorBlock::new);
    private static final VoxelShape SHAPE = Shapes.or(
            box(2, 0, 2, 14, 3, 14), box(3, 3, 3, 13, 15, 13), box(5, 15, 5, 11, 16, 11));

    public RiftInhibitorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.Z));
    }

    @Override
    public RiftInhibitorEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RiftInhibitorEntity(pos, state);
    }

    // Preserve the horizontal orientation stored by earlier versions of the block.
    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_AXIS, context.getHorizontalDirection().getAxis());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90, COUNTERCLOCKWISE_90 -> state.cycle(BlockStateProperties.HORIZONTAL_AXIS);
            default -> state;
        };
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("riftlight.inhibitor_hint").withStyle(ChatFormatting.GRAY));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (level instanceof ServerLevel world && !old.is(this)) Index.get(world).add(pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (level instanceof ServerLevel world && !next.is(this)) Index.get(world).remove(pos);
        super.onRemove(state, level, pos, next, moved);
    }

    public static boolean blocks(ServerLevel world, BlockPos feet) {
        return Index.get(world).covers(feet);
    }

    /** Older worlds stored only the protection index. Supply missing anchors before chunk sync. */
    @SubscribeEvent
    public static void restoreAnchors(ChunkEvent.Load event) {
        if (event.isNewChunk() || !(event.getLevel() instanceof ServerLevel world)
                || !(event.getChunk() instanceof LevelChunk chunk)) return;
        Set<BlockPos> positions = Index.get(world).chunks.get(chunk.getPos().toLong());
        if (positions == null) return;
        // The chunk may still be loading. Only use its local storage here.
        for (BlockPos pos : positions) {
            if (chunk.getBlockState(pos).is(Riftlight.INHIBITOR.get()) && chunk.getBlockEntity(pos) == null
                    && chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.IMMEDIATE) != null)
                chunk.setUnsaved(true);
        }
    }

    /** Index per dimension so a ward on the far side of a chunk boundary also works while unloaded. */
    private static final class Index extends SavedData {
        private static final Factory<Index> FACTORY = new Factory<>(Index::new, Index::load);
        private final Map<Long, Set<BlockPos>> chunks = new HashMap<>();

        static Index get(ServerLevel world) {
            return world.getDataStorage().computeIfAbsent(FACTORY, "riftlight_inhibitors");
        }

        private void add(BlockPos pos) {
            if (chunks.computeIfAbsent(ChunkPos.asLong(pos), key -> new HashSet<>()).add(pos.immutable())) setDirty();
        }

        private void remove(BlockPos pos) {
            long key = ChunkPos.asLong(pos);
            Set<BlockPos> positions = chunks.get(key);
            if (positions == null || !positions.remove(pos)) return;
            if (positions.isEmpty()) chunks.remove(key);
            setDirty();
        }

        private boolean covers(BlockPos feet) {
            if (chunks.isEmpty()) return false;
            // Even-sized cube: rift feet in [ward - 16, ward + 16) along all three axes.
            int x = feet.getX(), y = feet.getY(), z = feet.getZ();
            for (int cx = (x - 15) >> 4; cx <= (x + 16) >> 4; cx++) {
                for (int cz = (z - 15) >> 4; cz <= (z + 16) >> 4; cz++) {
                    Set<BlockPos> positions = chunks.get(ChunkPos.asLong(cx, cz));
                    if (positions == null) continue;
                    for (BlockPos p : positions) {
                        if (inside(x - p.getX()) && inside(y - p.getY()) && inside(z - p.getZ())) return true;
                    }
                }
            }
            return false;
        }

        private static boolean inside(int delta) {
            return delta >= -16 && delta < 16;
        }

        private static Index load(CompoundTag tag, HolderLookup.Provider registries) {
            Index index = new Index();
            for (long packed : tag.getLongArray("Wards")) index.add(BlockPos.of(packed));
            index.setDirty(false);
            return index;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putLongArray("Wards", chunks.values().stream().flatMap(Set::stream).mapToLong(BlockPos::asLong).toArray());
            return tag;
        }
    }
}
