package dev.riftlight;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Server-only queue for physical travellers. No client handshake, cutscene or waymark. */
@EventBusSubscriber(modid = Riftlight.ID)
public final class RiftBodies {
    private static final int MAX_PENDING = 256, PER_TICK = 16;
    private static final int WARM_PROBES = 2, SHOT_WAIT = 120;
    private static final Map<UUID, Crossing> PENDING = new LinkedHashMap<>();
    private static final Map<ServerLevel, Integer> GATES = new IdentityHashMap<>();
    private static int firstActive, firstWaiting;

    private RiftBodies() {}

    static void trackGate(ServerLevel level, boolean present) {
        if (present) GATES.merge(level, 1, Integer::sum);
        else GATES.computeIfPresent(level, (key, count) -> count == 1 ? null : count - 1);
    }

    // Ender pearls and returning tridents are coupled to their owners. A portal must not move
    // an owner to another world without the normal player handshake.
    private static boolean freeProjectile(Entity body) {
        return (body instanceof AbstractArrow && !(body instanceof ThrownTrident))
                || (body instanceof ThrowableProjectile && !(body instanceof ThrownEnderpearl));
    }

    private static boolean eligible(Entity body, ServerLevel from, ServerLevel to) {
        if (!(body instanceof Mob || body instanceof ItemEntity || body instanceof ExperienceOrb
                || body instanceof VehicleEntity || freeProjectile(body))) return false;
        var type = body.getType();
        return body.level() == from && body.isAlive() && !body.isRemoved() && !body.isSpectator()
                && !body.isPassenger() && !body.isVehicle() && !body.isOnPortalCooldown()
                && !(body instanceof LivingEntity living && living.isSleeping())
                && type.canSerialize() && !type.is(Tags.EntityTypes.BOSSES)
                && !type.is(Tags.EntityTypes.TELEPORTING_NOT_SUPPORTED)
                && body.canUsePortal(false) && body.canChangeDimensions(from, to);
    }

    static void enter(RiftEntity rift, Entity body) {
        if (!(rift.level() instanceof ServerLevel from) || !rift.isAlive() || rift.target() == null
                || PENDING.size() >= MAX_PENDING || PENDING.containsKey(body.getUUID()) || rift.released(body)) return;
        var server = from.getServer();
        ServerLevel to = server.getLevel(rift.target());
        if (to == null || to == from || !server.isLevelEnabled(to) || !eligible(body, from, to)) return;
        PENDING.put(body.getUUID(), new Crossing(rift, body, from, to, server.getTickCount()));
    }

    @SubscribeEvent
    public static void beforeShot(EntityTickEvent.Pre event) {
        Entity shot = event.getEntity();
        if (!(shot instanceof Projectile) || shot.level().isClientSide || PENDING.isEmpty()) return;
        Crossing waiting = PENDING.get(shot.getUUID());
        // A shot would otherwise travel out of the source chunk or hit a wall during terrain generation.
        if (waiting != null && waiting.body == shot) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void afterShot(EntityTickEvent.Post event) {
        Entity shot = event.getEntity();
        if (!(shot instanceof Projectile) || !(shot.level() instanceof ServerLevel level)
                || !GATES.containsKey(level)
                || !freeProjectile(shot) || !shot.isAlive() || shot.isOnPortalCooldown()) return;
        Vec3 end = shot.position(), start = shot.getPosition(0);
        double distance = start.distanceToSqr(end);
        // Only the actual flight segment, not extrapolated velocity. Ignore teleports and stationary arrows.
        if (distance < .01 || distance > 16 * 16) return;
        AABB path = new AABB(start, end).inflate(shot.getBbWidth() * .5, shot.getBbHeight(), shot.getBbWidth() * .5);
        RiftEntity first = null;
        double best = Double.MAX_VALUE;
        for (RiftEntity rift : level.getEntitiesOfClass(RiftEntity.class, path)) {
            if (rift.released(shot)) continue;
            double radius = rift.reach(shot);
            var box = new AABB(rift.getX() - radius, rift.getY() - shot.getBbHeight(), rift.getZ() - radius,
                    rift.getX() + radius, rift.getBoundingBox().maxY, rift.getZ() + radius);
            Vec3 hit = box.contains(start) ? start : box.clip(start, end).orElse(null);
            if (hit != null && start.distanceToSqr(hit) < best) {
                best = start.distanceToSqr(hit);
                first = rift;
            }
        }
        if (first != null) enter(first, shot);
    }

    private static final class Crossing {
        final RiftEntity gate;
        final Entity body;
        final ServerLevel from, to;
        final int queuedAt;
        int admittedAt;
        boolean admitted;
        final Vec3 entry, speed;
        RiftLanding search;

        Crossing(RiftEntity gate, Entity body, ServerLevel from, ServerLevel to, int start) {
            this.gate = gate;
            this.body = body;
            this.from = from;
            this.to = to;
            this.queuedAt = start;
            entry = body.position();
            speed = body instanceof Projectile ? body.getDeltaMovement() : Vec3.ZERO;
        }

        private boolean release() {
            if (gate.isAlive() && body.isAlive() && body.level() == from) gate.release(body);
            return true;
        }

        boolean expired(int now, boolean hasSlot) {
            // Pickup, merging, death, chunk unloading or another portal may have already consumed the source.
            if (!gate.isAlive() || !body.isAlive() || body.isRemoved() || body.level() != from) return true;
            boolean shot = body instanceof Projectile;
            if (body.distanceToSqr(shot ? entry : gate.position()) > 25) return release();
            // Frozen shots keep their original hard timeout, including time spent in the queue.
            if (shot && now - queuedAt >= RiftLanding.TIMEOUT) return release();
            if (!admitted) {
                // A slot freed by an earlier timeout in this pass wins over queue expiry.
                if (!hasSlot) return now - queuedAt >= (shot ? SHOT_WAIT : RiftLanding.TIMEOUT) && release();
                admitted = true;
                admittedAt = now;
            }
            return now - admittedAt >= RiftLanding.TIMEOUT && release();
        }

        boolean advance(boolean warmOnly) {
            if (from.getServer().getLevel(to.dimension()) != to || !from.getServer().isLevelEnabled(to)
                    || !eligible(body, from, to)) return release();
            Vec3 pos;
            if (warmOnly) {
                pos = RiftLanding.tryWarm(body, to, gate);
                if (pos == null) return false;
            } else {
                if (search == null) search = RiftLanding.acquire(body, to, gate, null);
                pos = search.tick();
                if (search.failed()) return release();
                if (pos == null) return false;
                pos = search.fit(body, pos);
                if (pos == null) return !search.deferred() && release();
            }

            // Let vanilla move the entity, retain its data, and fire NeoForge's cancellable transfer hook.
            // An item may have merged at the far end; never create a replacement or retry that instance.
            Entity arrived = body.changeDimension(new DimensionTransition(to, pos, speed,
                    body.getYRot(), body.getXRot(), DimensionTransition.PLACE_PORTAL_TICKET));
            if (arrived == null) return release();
            arrived.resetFallDistance();
            arrived.setPortalCooldown();
            return true;
        }

        void close() {
            if (search != null) search.close();
        }
    }

    static void process(int tick) {
        if (PENDING.isEmpty()) return;
        // Keep the first 16 leases in FIFO order. Never evict a cold region just to poll the tail.
        int active = 0;
        var it = PENDING.values().iterator();
        while (it.hasNext()) {
            Crossing trip = it.next();
            if (trip.expired(tick, active < PER_TICK)) {
                it.remove();
                trip.close();
            } else if (active < PER_TICK) active++;
        }
        if (active == 0) return;
        // Rotate the first poll as well as the waiting probes: the landing scan budget is shared.
        // Snapshot before changeDimension invokes other mods. New arrivals wait until next tick.
        Crossing[] batch = PENDING.values().toArray(Crossing[]::new);
        int waiting = batch.length - active;
        int probes = Math.min(waiting, WARM_PROBES);
        for (int i = 0; i < Math.min(active, PER_TICK - probes); i++)
            advance(batch[(firstActive + i) % active], false);
        firstActive = (firstActive + 1) % active;
        for (int i = 0; i < probes; i++)
            advance(batch[active + (firstWaiting + i) % waiting], true);
        firstWaiting = waiting == 0 ? 0 : (firstWaiting + probes) % waiting;
    }

    private static void advance(Crossing trip, boolean warmOnly) {
        UUID id = trip.body.getUUID();
        if (PENDING.get(id) == trip && trip.advance(warmOnly) && PENDING.remove(id, trip)) trip.close();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        GATES.remove(level);
        var it = PENDING.values().iterator();
        while (it.hasNext()) {
            Crossing trip = it.next();
            if (trip.from != level && trip.to != level) continue;
            it.remove();
            if (trip.from != level) trip.release();
            trip.close();
        }
    }

    static void stop() {
        PENDING.values().forEach(Crossing::close);
        PENDING.clear();
        GATES.clear();
        firstActive = firstWaiting = 0;
    }
}
