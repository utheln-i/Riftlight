package dev.riftlight;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A bounded, server-thread landing search. No blocks, platforms or portals are placed. */
final class RiftLanding implements AutoCloseable {
    static final int TIMEOUT = 600;
    private static final int MAX_REGIONS = 9, HALF_RANGE = 1000;
    private static final int HOME_RANGE = 24, HOME_SIDE = 2 * HOME_RANGE + 1;
    private static final int NEAR_HEIGHT = 7, WIDE_HEIGHT = 20;
    private static final TicketType<UUID> SEARCH = TicketType.create("riftlight_landing", UUID::compareTo, TIMEOUT + 1);

    // Shared by all dimensions in one server's post-tick batch. Reserve whole columns
    // before advancing iterators. No task ever loses a candidate when the budget runs out.
    private static int checksLeft, detoursLeft, warmLeft;

    static void beginBatch() {
        checksLeft = 32_768; // total candidate Y levels in normal searches
        detoursLeft = 4;    // at most four blocked-exit searches, each bounded by 9 x 7 x 9
        warmLeft = 2;       // independent exact checks when the entity queue is saturated
    }

    // One lease per trip. A burst and every subsequent visitor share a single search and chunk ticket.
    private static final Map<RiftEntity, RiftLanding> SHARED = new IdentityHashMap<>();
    private final Entity origin;
    @Nullable private final RiftEntity shared;
    private final EntityDimensions footprint;
    private int users, polledAt = Integer.MIN_VALUE;
    @Nullable private Vec3 ready;
    private final ServerLevel target;
    private final boolean random, endIslands;
    @Nullable private final Vec3 home;
    @Nullable private final BitSet homeColumns;
    private final double originX, originZ;
    private final int originY;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private int ticks, probes, regions;
    private boolean stopped, deferred;
    private ChunkPos ticket;
    private Iterator<BlockPos> columns;
    private double sampleX, sampleZ;

    static RiftLanding acquire(Entity traveller, ServerLevel target, @Nullable RiftEntity rift, @Nullable Vec3 home) {
        RiftLanding search = rift != null && rift.kind().randomOffset
                ? SHARED.computeIfAbsent(rift, key -> new RiftLanding(key, target, key, null))
                : new RiftLanding(traveller, target, null, home);
        search.users++;
        return search;
    }

    /** A queued body can use an already loaded exit without acquiring another region ticket.
     * Never create a binding here. A miss leaves the traveller in the normal queue. */
    @Nullable
    static Vec3 tryWarm(Entity traveller, ServerLevel target, RiftEntity rift) {
        if (warmLeft == 0) return null;
        boolean bound = rift.kind().randomOffset;
        Vec3 exit = bound ? rift.boundLanding() : null;
        if (bound && exit == null) return null;
        warmLeft--;
        RiftLanding probe = new RiftLanding(traveller, target, null, null);
        double x = bound ? exit.x : probe.originX, z = bound ? exit.z : probe.originZ;
        if (!probe.loaded(new ChunkPos(Mth.floor(x) >> 4, Mth.floor(z) >> 4))) return null;
        if (!bound) return probe.searchColumn(x, z, true);
        return probe.safe(traveller, probe.footprint, x, Mth.floor(exit.y), z) ? exit : null;
    }

    private RiftLanding(Entity origin, ServerLevel target, @Nullable RiftEntity shared, @Nullable Vec3 home) {
        this.origin = origin;
        this.target = target;
        this.shared = shared;
        this.random = shared != null;
        // Never bind the whole rift to a one-block gap just because an item got there first.
        this.footprint = random ? EntityType.PLAYER.getDimensions() : sizeOf(origin);
        this.home = home;
        this.homeColumns = home == null ? null : new BitSet(2 * HOME_SIDE * HOME_SIDE);
        var generator = target.getChunkSource().getGenerator();
        endIslands = home == null && generator instanceof NoiseBasedChunkGenerator noise && noise.stable(NoiseGeneratorSettings.END);
        if (home != null) {
            // The mark stores coordinates in the original world, even after a random jump.
            originX = home.x;
            originZ = home.z;
            originY = Mth.floor(home.y);
            return;
        }
        double scale = DimensionType.getTeleportationScale(origin.level().dimensionType(), target.dimensionType());
        WorldBorder border = target.getWorldBorder();
        double margin = footprint.width() * 0.5;
        originX = Mth.clamp(origin.getX() * scale, border.getMinX() + margin, border.getMaxX() - margin);
        originZ = Mth.clamp(origin.getZ() * scale, border.getMinZ() + margin, border.getMaxZ() - margin);
        originY = origin.getBlockY();
    }

    private static EntityDimensions sizeOf(Entity traveller) {
        EntityDimensions standing = traveller.getDimensions(Pose.STANDING);
        return EntityDimensions.fixed(Math.max(standing.width(), traveller.getBbWidth()),
                Math.max(standing.height(), traveller.getBbHeight()));
    }

    // Ordinary and return trips may resume their own iterator if the original column is no longer safe.
    boolean stillSafe(Vec3 pos) {
        return !stopped && safe(origin, sizeOf(origin), pos.x, Mth.floor(pos.y), pos.z);
    }

    @Nullable
    Vec3 tick() {
        if (stopped) return null;
        if (shared == null) return search();
        int now = target.getServer().getTickCount();
        if (polledAt == now) return ready;
        polledAt = now;

        Vec3 fixed = shared.boundLanding();
        if (fixed == null) {
            ready = search();
            if (ready != null) shared.bindLanding(ready);
        } else {
            // A previously bound exit only needs its own region loaded, never another random probe.
            if (ticket == null) {
                if (!target.getWorldBorder().isWithinBounds(fixed.x, fixed.z)
                        || fixed.y < target.getMinBuildHeight() || fixed.y >= target.getMaxBuildHeight()) {
                    stop();
                    return null;
                }
                hold(new ChunkPos(BlockPos.containing(fixed)));
            } else if (now % 200 == 0) {
                // Renew if continuous traffic outlives a single search ticket.
                hold(ticket);
            }
            ready = loaded(ticket) ? fixed : null;
        }
        return ready;
    }

    private void hold(ChunkPos region) {
        ticket = region;
        target.getChunkSource().addRegionTicket(SEARCH, ticket, 1, origin.getUUID());
    }

    private boolean loaded(ChunkPos region) {
        var source = target.getChunkSource();
        for (int x = region.x - 1; x <= region.x + 1; x++)
            for (int z = region.z - 1; z <= region.z + 1; z++)
                if (source.getChunkNow(x, z) == null) return false;
        return true;
    }

    @Nullable
    private Vec3 search() {
        if (++ticks > TIMEOUT) {
            stop();
            return null;
        }
        if (ticket == null && !requestRegion()) return null;

        // getChunkFuture can actually block on the server thread. A radius-1 ticket
        // lets the server generate in the background while we poll the 3x3 area.
        if (!loaded(ticket)) return null;

        int maxCost = home != null ? 2 * WIDE_HEIGHT + 1 : target.getHeight();
        if (checksLeft < maxCost) return null;
        if (columns == null) {
            // The four diagonal windows together cover the whole return annulus, within
            // the existing 3x3 leases. A ninth, one-sided probe is no longer necessary.
            int span = home != null && probes > 4 ? 13 : 8;
            columns = BlockPos.withinManhattan(BlockPos.containing(sampleX, 0, sampleZ), span, 0, span).iterator();
            Vec3 exact = searchColumn(sampleX, sampleZ, false);
            if (exact != null) return exact;
        }
        int budget = 48;
        while (columns.hasNext() && checksLeft >= maxCost && budget-- > 0) {
            var p = columns.next();
            double x = p.getX() + .5, z = p.getZ() + .5;
            if (x == sampleX && z == sampleZ) continue;
            Vec3 landing = searchColumn(x, z, false);
            if (landing != null) return landing;
        }
        if (!columns.hasNext()) {
            // Neighboring 3x3 regions often overlap. Update both tickets in the same server tick
            // so their shared chunks don't start unloading in between.
            release();
            requestRegion();
        }
        return null;
    }

    private boolean requestRegion() {
        var border = target.getWorldBorder();
        for (int i = 0; i < 12; i++) {
            // Vanilla End has a huge empty annulus. Filter candidate columns using
            // its cheap 2D island noise before spending a ticket on actual terrain.
            if (regions >= MAX_REGIONS || probes >= (endIslands ? 385 : home != null ? 8 : MAX_REGIONS)) {
                stop();
                return false;
            }
            int n = probes++;
            if (home != null) {
                // Try the four cardinal directions first, then widen the search on the diagonals.
                double angle = n * Math.PI / 2 + (n >= 4 ? Math.PI / 4 : 0);
                double radius = n < 4 ? 12 : 15;
                sampleX = Math.floor(originX + Math.cos(angle) * radius) + .5;
                sampleZ = Math.floor(originZ + Math.sin(angle) * radius) + .5;
            } else if (random) {
                sampleX = sample(originX, border.getMinX(), border.getMaxX());
                sampleZ = sample(originZ, border.getMinZ(), border.getMaxZ());
            } else if (n == 0) {
                sampleX = originX;
                sampleZ = originZ;
            } else if (endIslands) {
                // Outward rings with the first spoke aimed towards the main island.
                double angle = Math.atan2(-originZ, -originX) + (n - 1) % 12 * Math.PI / 6;
                double radius = 32 * (1 + (n - 1) / 12);
                sampleX = originX + Math.cos(angle) * radius;
                sampleZ = originZ + Math.sin(angle) * radius;
            } else {
                double angle = (n - 1) * Math.PI / 4;
                sampleX = originX + 16 * Math.round(Math.cos(angle));
                sampleZ = originZ + 16 * Math.round(Math.sin(angle));
            }
            if (!border.isWithinBounds(sampleX, sampleZ)) continue;
            int x = Mth.floor(sampleX), z = Mth.floor(sampleZ);
            if (endIslands && (random || n > 0) &&
                    target.getChunkSource().randomState().router().erosion().compute(new DensityFunction.SinglePointContext(x, 64, z)) < -0.06)
                continue;

            hold(new ChunkPos(x >> 4, z >> 4));
            regions++;
            return true;
        }
        return false;
    }

    private double sample(double center, double min, double max) {
        double low = Math.max(min, center - HALF_RANGE), high = Math.min(max, center + HALF_RANGE);
        return low + origin.getRandom().nextDouble() * (high - low);
    }

    @Nullable
    private Vec3 searchColumn(double x, double z, boolean warm) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        boolean skipNear = false;
        if (home != null) {
            double distanceSqr = Mth.square(x - originX) + Mth.square(z - originZ);
            if (distanceSqr < 10 * 10 || distanceSqr > HOME_RANGE * HOME_RANGE) return null;
            int index = (bx - Mth.floor(originX) + HOME_RANGE) * HOME_SIDE + bz - Mth.floor(originZ) + HOME_RANGE;
            int pass = probes <= 4 ? index : index + HOME_SIDE * HOME_SIDE;
            if (homeColumns.get(pass)) return null;
            skipNear = homeColumns.get(index);
            homeColumns.set(pass);
        }
        if (random && (Math.abs(x - originX) > HALF_RANGE || Math.abs(z - originZ) > HALF_RANGE)) return null;
        if (!target.getWorldBorder().isWithinBounds(x, z)) return null;
        var chunk = target.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null) return null;

        int bottom = target.getMinBuildHeight();
        int roof = target.dimensionType().hasCeiling()
                ? bottom + target.dimensionType().logicalHeight() : target.getMaxBuildHeight();
        int low = bottom + 1;
        int high = Math.min(roof - Mth.ceil(footprint.height()),
                chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz) + 1);
        if (home != null) {
            int verticalReach = probes <= 4 ? NEAR_HEIGHT : WIDE_HEIGHT;
            low = Math.max(low, originY - verticalReach);
            high = Math.min(high, originY + verticalReach);
        }
        if (low > high) return null;
        if (!warm) checksLeft -= high - low + 1;

        // Keep the closest safe Y on the exact scaled column, including caves.
        int preferred = Mth.clamp(originY, low, high);
        for (int delta = 0; preferred + delta <= high || preferred - delta >= low; delta++) {
            for (int sign = 1; sign >= (delta == 0 ? 1 : -1); sign -= 2) {
                int y = preferred + sign * delta;
                if (y < low || y > high || (skipNear && Math.abs(y - originY) <= NEAR_HEIGHT)) continue;
                if (!passable(chunk.getBlockState(cursor.set(bx, y, bz)))) continue;
                if (chunk.getBlockState(cursor.set(bx, y - 1, bz)).isAir()) continue;
                if (safe(random ? null : origin, footprint, x, y, z)) return new Vec3(x, y, z);
            }
        }
        return null;
    }

    /** A blocked bound exit can be adjusted for this visitor only. Never move or reroll the binding. */
    @Nullable
    Vec3 fit(Entity traveller, Vec3 pos) {
        deferred = false;
        if (!random) return stillSafe(pos) ? pos : null;
        EntityDimensions size = sizeOf(traveller);
        if (safe(traveller, size, pos.x, Mth.floor(pos.y), pos.z)) return pos;
        if (detoursLeft == 0) {
            deferred = true;
            return null;
        }
        detoursLeft--;
        var center = BlockPos.containing(pos);
        for (var p : BlockPos.withinManhattan(center, 4, 3, 4)) {
            double x = p.getX() + .5, z = p.getZ() + .5;
            if (Mth.square(x - pos.x) + Mth.square(z - pos.z) > 16) continue;
            if (Math.abs(x - originX) > HALF_RANGE || Math.abs(z - originZ) > HALF_RANGE) continue;
            if (safe(traveller, size, x, p.getY(), z)) return new Vec3(x, p.getY(), z);
        }
        return null;
    }

    private boolean safe(@Nullable Entity traveller, EntityDimensions size, double x, int y, double z) {
        AABB body = size.makeBoundingBox(x, y, z);
        int roof = target.dimensionType().hasCeiling()
                ? target.getMinBuildHeight() + target.dimensionType().logicalHeight() : target.getMaxBuildHeight();
        if (y <= target.getMinBuildHeight() || body.maxY > roof) return false;
        if (!target.getWorldBorder().isWithinBounds(body)) return false;
        // An exact scaled position may straddle several columns. Check every
        // supporting block, plus the full standing volume even when crouching.
        for (int bx = Mth.floor(body.minX); bx < body.maxX; bx++)
            for (int bz = Mth.floor(body.minZ); bz < body.maxZ; bz++) {
                var chunk = target.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
                if (chunk == null) return false;
                BlockState floor = chunk.getBlockState(cursor.set(bx, y - 1, bz));
                if (!floor.isCollisionShapeFullBlock(target, cursor) || !floor.getFluidState().isEmpty()
                        || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.POWDER_SNOW)
                        || floor.is(Blocks.FROSTED_ICE) || floor.is(BlockTags.LEAVES)
                        || floor.is(BlockTags.INVALID_SPAWN_INSIDE)) return false;
                for (int by = y; by < body.maxY; by++)
                    if (!passable(chunk.getBlockState(cursor.set(bx, by, bz)))) return false;
            }
        return target.noCollision(traveller, body) && (home == null || target.getEntitiesOfClass(
                RiftEntity.class, body.inflate(RiftGravity.RANGE + 1), RiftEntity::isAlive).isEmpty());
    }

    // Explicitly exclude fluids, portals, fire, powder snow and damaging plants,
    // even if those states have no collision boxes.
    private static boolean passable(BlockState state) {
        return state.isAir() || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN) || state.is(Blocks.LARGE_FERN);
    }

    boolean failed() {
        return stopped;
    }

    /** Only meaningful immediately after a null fit result, before the next visitor. */
    boolean deferred() {
        return deferred;
    }

    private void release() {
        if (ticket != null) target.getChunkSource().removeRegionTicket(SEARCH, ticket, 1, origin.getUUID());
        ticket = null;
        columns = null;
    }

    private void stop() {
        stopped = true;
        ready = null;
        release();
    }

    @Override
    public void close() {
        if (--users == 0 && shared == null) stop();
    }

    // Keep even a warm exit through this tick's entire batch. Releasing it after each individual
    // visitor would cancel and re-add the same region ticket dozens of times in one tick.
    static void finishBatch() {
        if (SHARED.isEmpty()) return;
        var it = SHARED.values().iterator();
        while (it.hasNext()) {
            RiftLanding landing = it.next();
            if (landing.users != 0) continue;
            landing.stop();
            it.remove();
        }
    }
}
