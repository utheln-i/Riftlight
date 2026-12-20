package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.riftlight.RiftEntity;
import dev.riftlight.RiftStalker;
import dev.riftlight.Riftlight;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Short-lived client geometry, independent of both the discarded mob and the persistent portal. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class StalkerBurst {
    private static final int LIFE = 32;
    private static final int LIMIT = 24;
    private static final List<Flash> ACTIVE = new ArrayList<>();
    private record Flash(ClientLevel level, long start, Vec3 base, boolean violet, int mode, int sourceId) {}

    private StalkerBurst() {}

    /** Priming, detonation and the residual aperture all use the same server-synced appearance. */
    public static int mode(RiftStalker mob) {
        return switch (mob.style()) {
            case RiftStalker.ECLIPSE -> 3; // 星渊虹吸
            case RiftStalker.CROWN -> 2;   // 星环封印 (legacy)
            default -> 1;                  // 碎界迸裂
        };
    }

    @SubscribeEvent
    public static void open(RiftStalker.Burst event) {
        var mob = event.getEntity();
        if (!(mob.level() instanceof ClientLevel world)) return;
        if (ACTIVE.size() == LIMIT) ACTIVE.removeFirst();
        ACTIVE.add(new Flash(world, world.getGameTime(), mob.position(), mob.kind().randomOffset, mode(mob), mob.getId()));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        ACTIVE.removeIf(f -> f.level != level || f.level.getGameTime() - f.start >= LIFE);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) ACTIVE.removeIf(f -> f.level == event.getLevel());
    }

    // A portal only unfolds if we actually witnessed this explosion. Loading a chunk never replays it.
    static float opening(RiftEntity rift, float partial) {
        for (Flash f : ACTIVE) {
            if (rift.level() != f.level || f.sourceId != rift.burstSourceId()) continue;
            float age = f.level.getGameTime() - f.start + partial;
            float t = f.mode == 3 ? BurstMesh.smooth(9, 20, age) : BurstMesh.smooth(0, 7, age);
            return .16f + .84f * t;
        }
        return 1;
    }

    static void charge(RiftStalker mob, float partial, Vec3 eye, PoseStack stack, MultiBufferSource buffers) {
        if (RiftShaders.active() && !RiftHalo.collectingEntities()) return;
        Vec3 delta = eye.subtract(mob.getPosition(partial));
        if (delta.lengthSqr() > 48 * 48) return;
        stack.pushPose();
        try {
            stack.translate(0, .86, 0);
            stack.mulPose(Axis.YP.rotation((float)Math.atan2(delta.x, delta.z)));
            new BurstMesh(buffers.getBuffer(RiftLayers.BURST.current()), stack.last(), mob.kind().randomOffset)
                    .prime(mode(mob), mob.charge(partial));
        } finally {
            stack.popPose();
        }
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (ACTIVE.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        var stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = RiftLayers.BURST.current();
        Vec3 eye = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (var f : ACTIVE) {
            if (f.level != mc.level || f.base.distanceToSqr(eye) > 80 * 80) continue;
            Vec3 center = f.base.add(0, 1.25, 0);
            if (!event.getFrustum().isVisible(AABB.ofSize(center, 7, 7, 7))) continue;
            Vec3 d = center.subtract(eye);
            float age = f.level.getGameTime() - f.start + partial;
            if (age < 0 || age >= LIFE) continue;
            stack.pushPose();
            try {
                stack.translate(d.x, d.y, d.z);
                stack.mulPose(Axis.YP.rotation((float)Math.atan2(-d.x, -d.z)));
                new BurstMesh(buffers.getBuffer(layer), stack.last(), f.violet).explode(f.mode, age);
            } finally {
                stack.popPose();
            }
        }
        buffers.endBatch(layer);
    }
}
