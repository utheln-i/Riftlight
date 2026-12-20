package dev.riftlight;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** The vanilla effect owns the clock. This tag only remembers where this particular trip began. */
@EventBusSubscriber(modid = Riftlight.ID)
public final class Waymark extends MobEffect {
    static final int RIFT_DURATION = 5 * 60 * 20;
    static final int BURST_DURATION = 3 * 60 * 20;
    private static final String KEY = "riftlight:waymark";
    private static final Set<ServerPlayer> EXPIRED = new HashSet<>();

    Waymark() {
        super(MobEffectCategory.NEUTRAL, 0x40B8FF);
    }

    static void grant(ServerPlayer player, ServerLevel origin, Vec3 anchor, int duration) {
        // The dimension change event has already cleared any previous journey.
        if (!player.isAlive() || player.level() == origin) return;
        var effect = new MobEffectInstance(Riftlight.WAYMARK, duration, 0, false, false, true);
        if (!player.addEffect(effect)) return;
        CompoundTag data = new CompoundTag();
        data.putString("Origin", origin.dimension().location().toString());
        data.putString("Away", player.level().dimension().location().toString());
        data.putDouble("X", anchor.x);
        data.putDouble("Y", anchor.y);
        data.putDouble("Z", anchor.z);
        // NeoForgeData is saved on logout, but not copied into a new player after death.
        player.getPersistentData().put(KEY, data);
    }

    private static void forget(ServerPlayer player) {
        EXPIRED.remove(player);
        player.getPersistentData().remove(KEY);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void expired(MobEffectEvent.Expired event) {
        var effect = event.getEffectInstance();
        if (event.getEntity() instanceof ServerPlayer player && effect != null && effect.getDuration() == 0
                && effect.getEffect().is(Riftlight.WAYMARK.getKey()) && player.getPersistentData().contains(KEY))
            EXPIRED.add(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void removed(MobEffectEvent.Remove event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getEffect().is(Riftlight.WAYMARK.getKey()))
            forget(player);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void died(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forget(player);
    }

    @SubscribeEvent
    public static void changedWorld(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        // Exiting the End via the credits can restore active effects on a replacement player.
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    private static void clear(ServerPlayer player) {
        forget(player);
        if (player.hasEffect(Riftlight.WAYMARK)) player.removeEffect(Riftlight.WAYMARK);
    }

    // Expired runs inside the active-effects iterator. Wait until it has actually removed
    // the mark. Milk, commands and totems use Remove and can never enter this queue.
    static void resolveExpired() {
        if (EXPIRED.isEmpty()) return;
        var due = Set.copyOf(EXPIRED);
        EXPIRED.clear();
        for (ServerPlayer player : due) {
            if (player.hasEffect(Riftlight.WAYMARK)) continue;
            // A second rift may still be waiting for its animation or its destination.
            // Only a completed dimension change invalidates the return. If the other
            // trip is cancelled, resume here after its lease has actually been closed.
            if (player.isAlive() && !player.isRemoved() && !player.hasDisconnected() && RiftTravel.pending(player)) {
                EXPIRED.add(player);
                continue;
            }
            CompoundTag data = player.getPersistentData().getCompound(KEY);
            player.getPersistentData().remove(KEY);
            if (!player.isAlive() || player.isRemoved() || player.hasDisconnected() ||
                    !data.getString("Away").equals(player.level().dimension().location().toString())) continue;
            ResourceLocation id = ResourceLocation.tryParse(data.getString("Origin"));
            ServerLevel home = id == null ? null :
                    player.serverLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
            Vec3 anchor = new Vec3(data.getDouble("X"), data.getDouble("Y"), data.getDouble("Z"));
            if (home == null || home == player.level() || !Double.isFinite(anchor.lengthSqr())) {
                failed(player);
                continue;
            }
            RiftTravel.returnHome(player, home, anchor);
        }
    }

    static void failed(ServerPlayer player) {
        // A container or resource reload can hide action-bar messages until they expire.
        player.sendSystemMessage(Component.translatable("riftlight.return_unavailable"));
    }

    static void clearQueue() {
        EXPIRED.clear();
    }
}
