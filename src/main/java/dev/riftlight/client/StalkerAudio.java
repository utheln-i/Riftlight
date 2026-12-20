package dev.riftlight.client;

import dev.riftlight.RiftStalker;
import dev.riftlight.Riftlight;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Keep the vanilla fuse local to the mob, but let the collapse outlive it. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class StalkerAudio {
    private static final Map<RiftStalker, Fuse> ACTIVE = new HashMap<>();

    private StalkerAudio() {}

    record Fuse(SoundInstance hiss, SoundInstance layer) {
        void play() {
            var manager = Minecraft.getInstance().getSoundManager();
            manager.play(hiss);
            manager.play(layer);
        }

        void stop() {
            var manager = Minecraft.getInstance().getSoundManager();
            manager.stop(hiss);
            manager.stop(layer);
        }
    }

    private static SoundInstance attached(RiftStalker mob, SoundEvent sound, float volume, float pitch) {
        return new EntityBoundSoundInstance(sound, SoundSource.HOSTILE, volume, pitch, mob, mob.getRandom().nextLong());
    }

    @SubscribeEvent
    public static void fuse(RiftStalker.Fuse event) {
        var mob = event.getEntity();
        Fuse last = ACTIVE.remove(mob);
        if (last != null) last.stop();
        if (mob.isSilent() || !event.started) return;
        Fuse fuse = new Fuse(attached(mob, SoundEvents.CREEPER_PRIMED, .7f, .5f),
                attached(mob, Riftlight.STALKER_PRIME.get(), 1, 1));
        ACTIVE.put(mob, fuse);
        fuse.play();
    }

    @SubscribeEvent
    public static void burst(RiftStalker.Burst event) {
        var mob = event.getEntity();
        Fuse fuse = ACTIVE.remove(mob);
        if (fuse != null) fuse.stop();
        if (mob.isSilent()) return;
        mob.level().playLocalSound(mob.getX(), mob.getY(), mob.getZ(),
                Riftlight.STALKER_BURST.get(), SoundSource.HOSTILE, 1, 1, false);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        ACTIVE.entrySet().removeIf(entry -> {
            if (entry.getKey().isAlive() && !entry.getKey().isSilent()) return false;
            entry.getValue().stop();
            return true;
        });
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        ACTIVE.values().forEach(Fuse::stop);
        ACTIVE.clear();
    }
}
