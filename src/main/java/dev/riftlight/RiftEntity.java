package dev.riftlight;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A stationary world anchor. The destination remains server-side. */
public final class RiftEntity extends Entity {
    public static final int LIFETIME = 3 * 60 * 20;
    private static final EntityDataAccessor<Integer> LOOK =
            SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FROM_BURST =
            SynchedEntityData.defineId(RiftEntity.class, EntityDataSerializers.BOOLEAN);
    private static final RiftKind[] KINDS = RiftKind.values();
    private static final byte RELEASE = 81;
    private static final int RELEASE_TICKS = 200;
    private final Map<UUID, Long> retryAfter = new HashMap<>();
    // The source ID matters only for the initial animation. Never persist session-local entity IDs.
    private int burstSourceId;
    private boolean indexed;
    private long releaseUntil;
    private long expiresAt;
    private ResourceKey<Level> target;
    @Nullable private Vec3 boundLanding;

    public RiftEntity(EntityType<? extends RiftEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
    }

    // The entity manager attaches this callback only after the join event and UUID check,
    // including entities restored from disk. Chunk unload can detach the same callback twice.
    @Override
    public void setLevelCallback(EntityInLevelCallback callback) {
        super.setLevelCallback(callback);
        boolean present = callback != EntityInLevelCallback.NULL;
        if (level() instanceof ServerLevel server && indexed != present) {
            indexed = present;
            RiftBodies.trackGate(server, present);
        }
    }

    public static RiftEntity spawn(ServerLevel from, Vec3 base, RiftKind kind, int variant, ResourceKey<Level> target) {
        return spawn(from, base, kind, variant, target, false, 0);
    }

    static RiftEntity spawnBurst(ServerLevel from, Vec3 base, RiftKind kind, int sourceId) {
        var destinations = RiftConfig.destinations(from);
        if (destinations.isEmpty()) return null;
        var random = from.getRandom();
        var target = destinations.get(random.nextInt(destinations.size()));
        return spawn(from, base, kind, random.nextInt(3), target, true, sourceId);
    }

    private static RiftEntity spawn(ServerLevel from, Vec3 base, RiftKind kind, int variant,
                                    ResourceKey<Level> target, boolean fromBurst, int sourceId) {
        if (target == null || from.dimension().equals(target) || from.getServer().getLevel(target) == null
                || RiftInhibitorBlock.blocks(from, BlockPos.containing(base))) return null;
        var rift = new RiftEntity(Riftlight.RIFT.get(), from);
        rift.entityData.set(LOOK, 3 * kind.ordinal() + Mth.clamp(variant, 0, 2));
        rift.entityData.set(FROM_BURST, fromBurst);
        rift.burstSourceId = sourceId;
        rift.target = target;
        rift.expiresAt = from.getGameTime() + LIFETIME;
        rift.setPos(base);
        return from.addFreshEntity(rift) ? rift : null;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(LOOK, 0);
        builder.define(FROM_BURST, false);
    }

    public RiftKind kind() { return KINDS[entityData.get(LOOK) / 3]; }
    public int variant() { return entityData.get(LOOK) % 3; }
    public boolean fromBurst() { return entityData.get(FROM_BURST); }
    public int burstSourceId() { return burstSourceId; }

    @Override
    public ClientboundAddEntityPacket getAddEntityPacket(ServerEntity tracking) {
        return new ClientboundAddEntityPacket(this, tracking, burstSourceId);
    }

    @Override
    public void recreateFromPacket(ClientboundAddEntityPacket packet) {
        super.recreateFromPacket(packet);
        burstSourceId = packet.getData();
    }
    public ResourceKey<Level> target() { return target; }

    /** Server-only. The first successful search owns this coordinate for the life of the rift. */
    @Nullable Vec3 boundLanding() { return boundLanding; }

    void bindLanding(Vec3 pos) {
        if (kind().randomOffset && boundLanding == null) boundLanding = pos;
    }

    boolean released(Entity body) {
        return level().getGameTime() < retryAfter.getOrDefault(body.getUUID(), 0L);
    }

    double reach(Entity body) {
        return (kind().pulls ? .61 : .32) + body.getBbWidth() * .5;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        if (target == null || level.getGameTime() >= expiresAt || target.equals(level.dimension())
                || level.getServer().getLevel(target) == null) {
            discard();
            return;
        }
        if (!retryAfter.isEmpty() && tickCount % 40 == 0) {
            retryAfter.values().removeIf(until -> until <= level.getGameTime());
        }
        if (kind().pulls) RiftGravity.pullEntities(this, level);
        for (Entity body : level.getEntities(this, getBoundingBox())) {
            if (body.isOnPortalCooldown() || released(body)) continue;
            // The sprite faces each observer independently, so the entry zone is rotationally symmetric.
            double dx = body.getX() - getX(), dz = body.getZ() - getZ();
            double radius = reach(body);
            if (dx * dx + dz * dz > radius * radius) continue;
            if (body instanceof ServerPlayer player) {
                if (!player.isSpectator() && !player.isChangingDimension() && !player.isVehicle()
                        && !player.isPassenger() && player.canUsePortal(false)) RiftTravel.enter(this, player);
            } else {
                RiftBodies.enter(this, body);
            }
        }
    }

    // Avoid trapping a failed traveller inside the same hole or repeating a failed search every tick.
    void release(Entity body) {
        retryAfter.put(body.getUUID(), level().getGameTime() + RELEASE_TICKS);
        if (body instanceof ServerPlayer player) {
            player.connection.send(new ClientboundEntityEventPacket(this, RELEASE));
        }
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == RELEASE) releaseUntil = level().getGameTime() + RELEASE_TICKS;
        else super.handleEntityEvent(id);
    }

    public boolean pullsLocalPlayer() {
        return kind().pulls && level().getGameTime() >= releaseUntil;
    }

    @Override public boolean isAttackable() { return false; }
    @Override public boolean canUsePortal(boolean passengers) { return false; }
    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(1.3); }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Kind", kind().id());
        tag.putInt("Variant", variant());
        tag.putBoolean("FromBurst", fromBurst());
        tag.putLong("ExpiresAt", expiresAt);
        if (target != null) tag.putString("Target", target.location().toString());
        if (boundLanding != null) {
            CompoundTag pos = new CompoundTag();
            pos.putDouble("X", boundLanding.x);
            pos.putDouble("Y", boundLanding.y);
            pos.putDouble("Z", boundLanding.z);
            tag.put("BoundLanding", pos);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        RiftKind kind = RiftKind.fromId(tag.getString("Kind"));
        entityData.set(LOOK, 3 * kind.ordinal() + Mth.clamp(tag.getInt("Variant"), 0, 2));
        entityData.set(FROM_BURST, tag.getBoolean("FromBurst"));
        expiresAt = tag.getLong("ExpiresAt");
        ResourceLocation loc = ResourceLocation.tryParse(tag.getString("Target"));
        target = loc == null ? null : ResourceKey.create(Registries.DIMENSION, loc);
        boundLanding = null;
        if (kind.randomOffset && tag.contains("BoundLanding", Tag.TAG_COMPOUND)) {
            CompoundTag pos = tag.getCompound("BoundLanding");
            if (pos.contains("X", Tag.TAG_DOUBLE) && pos.contains("Y", Tag.TAG_DOUBLE) && pos.contains("Z", Tag.TAG_DOUBLE)) {
                Vec3 saved = new Vec3(pos.getDouble("X"), pos.getDouble("Y"), pos.getDouble("Z"));
                if (Double.isFinite(saved.lengthSqr()) && saved.y == Math.floor(saved.y)) boundLanding = saved;
            }
        }
    }
}
