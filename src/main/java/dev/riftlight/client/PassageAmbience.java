package dev.riftlight.client;

import dev.riftlight.RiftKind;
import dev.riftlight.Riftlight;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

/** One listener-relative sound. Only the continuous sample loops, never its fade-in. */
final class PassageAmbience extends AbstractTickableSoundInstance {
    private final long start = Util.getMillis();
    private long releaseAt = -1;
    private float releaseVolume;

    PassageAmbience(RiftKind kind) {
        super((kind.pulls ? Riftlight.COLLAPSE : Riftlight.RIFT_TEAR).get(),
                SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        relative = true;
        attenuation = SoundInstance.Attenuation.NONE;
        looping = true;
        delay = 0;
        volume = 0;
    }

    @Override public boolean canStartSilent() { return true; }

    @Override public void tick() {
        long now = Util.getMillis();
        if (releaseAt >= 0) {
            volume = releaseVolume * (1 - ease((now - releaseAt) / 200f));
            if (now - releaseAt >= 200) stop();
        } else {
            // Keep long searches softer. Vanilla clears the mixer when it replaces the level.
            long ms = now - start;
            volume = ease(ms / 230f) * (0.83f - 0.27f * ease((ms - 550) / 350f));
        }
    }

    private static float ease(float progress) {
        float t = Mth.clamp(progress, 0, 1);
        return t * t * (3 - 2 * t);
    }

    void fadeOut() {
        if (releaseAt < 0) {
            releaseAt = Util.getMillis();
            releaseVolume = volume;
        }
    }

    void dispose() {
        stop();
        Minecraft.getInstance().getSoundManager().stop(this);
    }
}
