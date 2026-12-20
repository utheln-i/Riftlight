package dev.riftlight;

import dev.riftlight.RiftProtocol.Phase;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Riftlight.ID)
public final class RiftTravel {
    private static final Map<UUID, Trip> PENDING = new HashMap<>();
    private static int nextId;

    private enum Route { RIFT, BURST, HOME }

    private RiftTravel() {}

    static void enter(RiftEntity rift, ServerPlayer player) {
        begin(player, player.serverLevel().getServer().getLevel(rift.target()), Route.RIFT, rift.position(), rift);
    }

    static void burst(ServerPlayer player, Vec3 center, @Nullable RiftEntity rift) {
        ServerLevel target = rift == null ? null : player.serverLevel().getServer().getLevel(rift.target());
        begin(player, target, Route.BURST, center, rift);
    }

    static void returnHome(ServerPlayer player, ServerLevel target, Vec3 anchor) {
        begin(player, target, Route.HOME, anchor, null);
    }

    static boolean pending(ServerPlayer player) {
        return PENDING.containsKey(player.getUUID());
    }

    private static void begin(ServerPlayer player, @Nullable ServerLevel target, Route route,
                              Vec3 anchor, @Nullable RiftEntity rift) {
        if (!player.isAlive() || player.isRemoved()
                || player.isChangingDimension() || (route != Route.HOME && player.isSpectator())) return;
        Trip pending = PENDING.get(player.getUUID());
        if (pending != null) {
            // A second blast must not queue a second trip or trap the traveller if the first trip fails.
            if (route == Route.BURST && rift != null && rift != pending.rift) rift.release(player);
            return;
        }
        var server = player.serverLevel().getServer();
        if (target == null || target == player.level() || !server.isLevelEnabled(target)
                || !player.canChangeDimensions(player.level(), target)) {
            reject(player, route, rift);
            return;
        }
        if (player.isSleeping()) {
            if (route != Route.HOME) return;
            player.stopSleepInBed(true, true);
        }
        if (player.isPassenger()) player.stopRiding();
        if (player.isPassenger()) {
            reject(player, route, rift);
            return;
        }
        Trip trip = new Trip(player, route, anchor, rift, target, server.getTickCount());
        PENDING.put(player.getUUID(), trip);
        trip.signal(Phase.ENTER);
    }

    static void covered(ServerPlayer player, int id) {
        Trip trip = PENDING.get(player.getUUID());
        if (trip != null && player == trip.player && id == trip.id && !trip.covered) {
            trip.covered = true;
            trip.coveredAt = player.serverLevel().getServer().getTickCount();
        }
    }

    private static void reject(ServerPlayer player, Route route, @Nullable RiftEntity rift) {
        if (route == Route.HOME) {
            Waymark.failed(player);
            return;
        }
        if (rift != null && rift.isAlive()) rift.release(player);
        String key = rift == null ? "riftlight.burst_unavailable" : "riftlight.unavailable";
        player.displayClientMessage(Component.translatable(key), true);
    }

    private static final class Trip {
        final int id = ++nextId;
        final ServerPlayer player;
        final Route route;
        final Vec3 anchor;
        final RiftEntity rift;
        final RiftKind kind;
        final ServerLevel source, target;
        final RiftLanding landing;
        final int start;
        boolean covered;
        int coveredAt;
        Vec3 position;

        Trip(ServerPlayer player, Route route, Vec3 anchor, @Nullable RiftEntity rift, ServerLevel target, int start) {
            this.player = player;
            this.route = route;
            this.anchor = anchor;
            this.rift = rift;
            this.kind = rift == null ? RiftKind.NORMAL : rift.kind();
            this.source = player.serverLevel();
            this.target = target;
            this.landing = RiftLanding.acquire(player, target, rift, route == Route.HOME ? anchor : null);
            this.start = start;
        }

        void signal(Phase phase) {
            new RiftProtocol.Signal(id, phase, kind).send(player);
        }

        private boolean cancel(boolean showFailure) {
            signal(Phase.CANCEL);
            if (showFailure) reject(player, route, rift);
            return true;
        }

        boolean finished(int tick) {
            if (player.hasDisconnected()) return true;
            if (player.isRemoved() || !player.isAlive() || (route != Route.HOME && player.isSpectator())
                    || player.isChangingDimension()
                    || player.level() != source) return cancel(false);

            int elapsed = tick - start;
            // A direct hit is committed at impact. Only walking into a rift requires staying close.
            if ((route == Route.RIFT && (!rift.isAlive() || player.distanceToSqr(rift) > 25))
                    || player.isSleeping() || player.isPassenger() || target.getServer().getLevel(target.dimension()) != target
                    || !target.getServer().isLevelEnabled(target)) return cancel(true);

            if (route == Route.HOME) {
                // Expiry is automatic: the player may still have a menu open. Give the
                // animation its own deadline and don't request chunks while the UI is busy.
                if (!covered) return elapsed >= RiftLanding.TIMEOUT && cancel(true);
                if (tick - coveredAt >= RiftLanding.TIMEOUT) return cancel(true);
            } else if (elapsed >= RiftLanding.TIMEOUT || (!covered && elapsed >= 200)) return cancel(true);

            boolean canCross = covered && elapsed >= RiftProtocol.OPEN_TICKS;
            if (canCross && !kind.randomOffset && position != null && !landing.stillSafe(position)) position = null;
            if (position == null || kind.randomOffset) position = landing.tick();
            if (landing.failed()) return cancel(true);
            if (!canCross || position == null) return false;
            if (!player.canChangeDimensions(source, target)) return cancel(true);
            if (kind.randomOffset) {
                position = landing.fit(player, position);
                if (position == null) return !landing.deferred() && cancel(true);
            }

            var transition = new DimensionTransition(target, position, Vec3.ZERO, player.getYRot(), player.getXRot(),
                    DimensionTransition.PLACE_PORTAL_TICKET);
            if (player.changeDimension(transition) == null) return cancel(true);
            player.setDeltaMovement(Vec3.ZERO);
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
            player.resetFallDistance();
            player.setPortalCooldown(60);
            if (route != Route.HOME && player.level() == target)
                Waymark.grant(player, source, anchor, rift.fromBurst() ? Waymark.BURST_DURATION : Waymark.RIFT_DURATION);
            signal(Phase.ARRIVE);
            return true;
        }
    }

    @SubscribeEvent
    public static void process(ServerTickEvent.Post event) {
        // Run outside the entity tick loops so both worlds can safely update their player lists.
        RiftLanding.beginBatch();
        var it = PENDING.values().iterator();
        while (it.hasNext()) {
            Trip trip = it.next();
            if (trip.finished(event.getServer().getTickCount())) {
                trip.landing.close();
                it.remove();
            }
        }
        // Resolve marks after completed/cancelled trips have freed their slots.
        Waymark.resolveExpired();
        // Players and returning waymarks always get first access to the shared exit.
        RiftBodies.process(event.getServer().getTickCount());
        RiftLanding.finishBatch();
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        PENDING.values().forEach(t -> t.landing.close());
        PENDING.clear();
        RiftBodies.stop();
        RiftLanding.finishBatch();
        Waymark.clearQueue();
    }
}
