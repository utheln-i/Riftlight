package dev.riftlight;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/** The single-item projectile carries its own colour and kind through vanilla entity sync and saves. */
public final class ThrownRiftBottle extends ThrowableItemProjectile {
    public ThrownRiftBottle(EntityType<? extends ThrownRiftBottle> type, Level level) {
        super(type, level);
    }

    public ThrownRiftBottle(ServerLevel level, LivingEntity shooter, ItemStack stack) {
        super(Riftlight.BOTTLE.get(), shooter, level);
        setItem(stack);
    }

    @Override protected Item getDefaultItem() { return Riftlight.BOTTLED_RIFT.get(); }
    @Override protected double getDefaultGravity() { return .05; }

    @Override
    protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (!(level() instanceof ServerLevel world) || isRemoved()) return;
        if (getItem().getItem() instanceof RiftBottleItem bottle) {
            RiftKind kind = bottle.kind;
            Vec3 hitPoint = hit.getLocation();
            // Keep the glass break, without vanilla's potion event (swirls and item debris).
            world.playSound(null, hitPoint.x, hitPoint.y, hitPoint.z, SoundEvents.SPLASH_POTION_BREAK,
                    SoundSource.NEUTRAL, 1, .9f + world.random.nextFloat() * .1f);
            RiftEntity made = open(world, base(hit), kind);
            new RiftProtocol.Impact(hitPoint, kind, made == null ? -1 : made.getId()).send(world);
        }
        discard();
    }

    private static Vec3 base(HitResult hit) {
        if (hit instanceof EntityHitResult entity) return entity.getEntity().position().add(0, .125, 0);
        BlockHitResult block = (BlockHitResult) hit;
        Direction face = block.getDirection();
        Vec3 p = hit.getLocation();
        // Keep the actual surface height for slabs. Move the opening just clear of a wall or ceiling.
        if (face == Direction.UP) return new Vec3(block.getBlockPos().getX() + .5, p.y + .125, block.getBlockPos().getZ() + .5);
        if (face == Direction.DOWN) return p.add(0, -2.625, 0);
        return p.relative(face, .925);
    }

    private RiftEntity open(ServerLevel world, Vec3 base, RiftKind kind) {
        var targets = RiftConfig.destinations(world);
        if (!RiftConfig.canSpawn(world) || targets.isEmpty()) {
            explain("riftlight.bottle_unavailable");
            return null;
        }
        if (RiftInhibitorBlock.blocks(world, BlockPos.containing(base))) {
            explain("riftlight.inhibited");
            return null;
        }
        AABB space = AABB.ofSize(base.add(0, 1.25, 0), 1.8, 2.5, 1.8);
        if (!clearSpace(world, space)) {
            explain("riftlight.blocked");
            return null;
        }
        var dest = targets.get(world.random.nextInt(targets.size()));
        var rift = RiftEntity.spawn(world, base, kind, world.random.nextInt(3), dest);
        if (rift == null) explain("riftlight.blocked");
        return rift;
    }

    private void explain(String message) {
        if (getOwner() instanceof ServerPlayer player)
            player.displayClientMessage(Component.translatable(message), true);
    }

    /** Check the entire swept volume, then permissions for all fragile blocks, before removing any. */
    private boolean clearSpace(ServerLevel world, AABB space) {
        BlockPos min = BlockPos.containing(space.minX, space.minY, space.minZ);
        BlockPos max = BlockPos.containing(space.maxX - 1e-6, space.maxY - 1e-6, space.maxZ - 1e-6);
        if (!world.isInWorldBounds(min) || !world.isInWorldBounds(max)
                || !world.getWorldBorder().isWithinBounds(space)) return false;
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++)
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++)
                if (world.getChunkSource().getChunkNow(x, z) == null) return false;
        var plants = new ArrayList<BlockPos>();
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            BlockState state = world.getBlockState(pos);
            if (state.isAir()) continue;
            if (!state.getFluidState().isEmpty()) return false;
            if (fragile(world, pos, state)) {
                plants.add(pos.immutable());
            } else {
                var shape = state.getCollisionShape(world, pos);
                if (!shape.isEmpty() && shape.move(pos.getX(), pos.getY(), pos.getZ()).bounds().intersects(space))
                    return false;
            }
        }
        if (!plants.isEmpty()) {
            var owner = getOwner();
            ServerPlayer actor = owner instanceof ServerPlayer player ? player : FakePlayerFactory.getMinecraft(world);
            for (BlockPos pos : plants) {
                // A player-owned projectile already delegates the level permission check to its owner.
                if (!mayInteract(world, pos) || (owner != actor && !world.mayInteract(actor, pos))
                        || CommonHooks.fireBlockBreak(world, actor.gameMode.getGameModeForPlayer(), actor,
                                pos, world.getBlockState(pos)).isCanceled()) return false;
            }
            for (BlockPos pos : plants) {
                BlockState state = world.getBlockState(pos);
                // Removing the lower half of a plant can already have removed the upper half.
                if (state.isAir()) continue;
                if (!fragile(world, pos, state) || !world.destroyBlock(pos, true, this)) return false;
            }
        }
        return world.noCollision(space) && !world.containsAnyLiquid(space);
    }

    private static boolean fragile(ServerLevel world, BlockPos pos, BlockState state) {
        if (state.hasBlockEntity() || !state.getFluidState().isEmpty() || state.is(BlockTags.CROPS)
                || state.is(BlockTags.SAPLINGS)) return false;
        float hardness = state.getDestroySpeed(world, pos);
        return hardness >= 0 && hardness <= .2f && (state.getBlock() instanceof BushBlock
                || state.is(BlockTags.FLOWERS) || state.is(BlockTags.LEAVES)
                || state.is(BlockTags.REPLACEABLE) || state.is(Blocks.SNOW) || state.is(Blocks.VINE));
    }
}
