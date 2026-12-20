package dev.riftlight;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Riftlight.ID)
public final class RiftSpawning {
    private static final int MIN = 8, MAX = 32;
    private static final int AREA_RADIUS = 32, AREA_LIMIT = 2;
    private static final int[] HEIGHT_OFFSETS = {0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5, -6, 6, -7, 7, -8, 8};

    private RiftSpawning() {}

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        double chance = RiftConfig.CHANCE.get();
        if (chance <= 0 || !server.tickRateManager().runsNormally()) return;
        int interval = RiftConfig.INTERVAL_SECONDS.get() * 20;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            // Stagger the attempts across the interval without keeping a map of online players.
            if ((server.getTickCount() + (long) player.getUUID().hashCode()) % interval != 0) continue;
            if (!player.isAlive() || player.isSpectator() || player.isSleeping() || player.isChangingDimension()) continue;
            ServerLevel level = player.serverLevel();
            if (RiftConfig.canSpawn(level) && level.random.nextDouble() < chance) trySpawn(level, player);
        }
    }

    private static void trySpawn(ServerLevel level, ServerPlayer player) {
        var targets = RiftConfig.destinations(level);
        if (targets.isEmpty()) return;
        // One query covers every candidate's entire neighborhood. All four kinds share the cap.
        var nearby = level.getEntitiesOfClass(RiftEntity.class, player.getBoundingBox().inflate(AREA_RADIUS + MAX));
        if (full(nearby, player.position())) return;
        // A second player's roll must not add a third portal to an occupied player area.
        var occupied = level.players().stream()
                .filter(p -> p != player && !p.isSpectator() && p.distanceToSqr(player) <= (MAX + AREA_RADIUS) * (MAX + AREA_RADIUS))
                .filter(p -> full(level.getEntitiesOfClass(RiftEntity.class, p.getBoundingBox().inflate(AREA_RADIUS)), p.position()))
                .toList();

        var random = level.random;
        for (int attempt = 0; attempt < 32; attempt++) {
            int x = player.getBlockX() + random.nextInt(2 * MAX + 1) - MAX;
            int z = player.getBlockZ() + random.nextInt(2 * MAX + 1) - MAX;
            double dx = x + 0.5 - player.getX(), dz = z + 0.5 - player.getZ();
            double horizontal = dx * dx + dz * dz;
            if (horizontal <= MIN * MIN || horizontal > MAX * MAX || !loaded(level, player, x, z)) continue;
            for (int offset : HEIGHT_OFFSETS) {
                BlockPos feet = new BlockPos(x, player.getBlockY() + offset, z);
                Vec3 base = Vec3.atBottomCenterOf(feet).add(0, 0.125, 0);
                if (player.distanceToSqr(base) > MAX * MAX || !fits(level, player, feet, base, nearby)) continue;
                if (full(nearby, base) || occupied.stream().anyMatch(p -> p.distanceToSqr(base) <= AREA_RADIUS * AREA_RADIUS)) continue;
                if (level.players().stream().anyMatch(p -> !p.isSpectator() && p.distanceToSqr(base) <= MIN * MIN)) continue;
                var kinds = RiftKind.values();
                if (RiftEntity.spawn(level, base, kinds[random.nextInt(kinds.length)], random.nextInt(3),
                        targets.get(random.nextInt(targets.size()))) != null) return;
            }
        }
    }

    private static boolean full(List<RiftEntity> nearby, Vec3 center) {
        int count = 0;
        for (var rift : nearby) {
            if (rift.distanceToSqr(center) <= AREA_RADIUS * AREA_RADIUS && ++count >= AREA_LIMIT) return true;
        }
        return false;
    }

    /** Cover both the collision volume and the full line of sight without requesting chunks. */
    private static boolean loaded(ServerLevel level, ServerPlayer player, int x, int z) {
        int minX = (Math.min(x, player.getBlockX()) - 2) >> 4;
        int maxX = (Math.max(x, player.getBlockX()) + 2) >> 4;
        int minZ = (Math.min(z, player.getBlockZ()) - 2) >> 4;
        int maxZ = (Math.max(z, player.getBlockZ()) + 2) >> 4;
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }

    private static boolean fits(ServerLevel level, ServerPlayer player, BlockPos feet, Vec3 base, List<RiftEntity> nearby) {
        BlockPos floor = feet.below();
        if (!level.isInWorldBounds(floor) || !level.isInWorldBounds(feet.above(2)) ||
                !level.isPositionEntityTicking(feet) || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP))
            return false;

        Vec3 center = base.add(0, 1.25, 0);
        // The widest rotating silhouette sweeps a diameter just under 1.8 blocks.
        AABB box = AABB.ofSize(center, 1.8, 2.5, 1.8);
        if (!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(box) || level.containsAnyLiquid(box))
            return false;
        // Rift entities have no solid collision, but their openings must not overlap.
        for (var rift : nearby) if (rift.getBoundingBox().intersects(box)) return false;
        var ray = new ClipContext(player.getEyePosition(), center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
        return level.clip(ray).getType() == HitResult.Type.MISS;
    }
}
