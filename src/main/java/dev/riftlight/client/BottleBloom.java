package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.riftlight.RiftEntity;
import dev.riftlight.RiftProtocol.Impact;
import dev.riftlight.Riftlight;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** One local clock for impact, apparition and aperture. Never inferred from a newly tracked rift. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class BottleBloom {
    private static final int LIMIT = 24;
    private static final int SPLASH = 14, LIFE = 26;
    private static final Int2ObjectLinkedOpenHashMap<Flash> ACTIVE = new Int2ObjectLinkedOpenHashMap<>();
    private static int nextMiss;

    private record Flash(ClientLevel level, long started, Impact hit) {
        float age(float partial) { return level.getGameTime() - started + partial; }
    }

    private BottleBloom() {}

    public static void receive(Impact hit) {
        var world = Minecraft.getInstance().level;
        if (world == null) return;
        if (ACTIVE.size() >= LIMIT) ACTIVE.removeFirst();
        int key = hit.riftId() < 0 ? --nextMiss : hit.riftId();
        ACTIVE.put(key, new Flash(world, world.getGameTime(), hit));
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        var world = Minecraft.getInstance().level;
        ACTIVE.values().removeIf(f -> f.level != world || f.age(0) >= (f.hit.riftId() < 0 ? SPLASH : LIFE));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) ACTIVE.clear();
    }

    // Rifts expand horizontally. Black holes grow in all three axes.
    static float opening(RiftEntity rift, float partial, PoseStack stack) {
        if (ACTIVE.isEmpty()) return 1;
        var f = ACTIVE.get(rift.getId());
        if (f == null || f.level != rift.level()) return 1;
        float age = f.age(partial);
        boolean hole = rift.kind().pulls;
        float grow = BurstMesh.smooth(7, hole ? 18 : 16, age);
        if (grow <= 0) return 0;
        if (grow < 1) stack.scale(grow, hole ? grow : 1, grow);
        return 1;
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (ACTIVE.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        var stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var layer = RiftLayers.BURST.current();
        var eye = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Flash f : ACTIVE.values()) {
            if (f.level != mc.level) continue;
            float t = f.age(partial);
            Vec3 hit = f.hit.point();
            if (t < 0 || t >= LIFE || hit.distanceToSqr(eye) > 50*50 ||
                    !event.getFrustum().isVisible(AABB.ofSize(hit.add(0, .6, 0), 6, 8, 6))) continue;
            boolean purple = f.hit.kind().randomOffset;
            if (t < SPLASH) {
                Vec3 d = hit.subtract(eye);
                stack.pushPose();
                stack.translate(d.x, d.y + .045, d.z);
                stack.mulPose(Axis.YP.rotation((float)Math.atan2(-d.x, -d.z)));
                new BurstMesh(buffers.getBuffer(layer), stack.last(), purple).splash(t);
                stack.popPose();
            }
            // Only resolve a successful opening, by entity ID. A wall impact and the
            // safe portal centre need not coincide. Unrelated portals are never touched.
            if (t < 2 || f.hit.riftId() < 0 ||
                    !(f.level.getEntity(f.hit.riftId()) instanceof RiftEntity rift)) continue;
            Vec3 d = rift.position().add(0, 1.25, 0).subtract(eye);
            stack.pushPose();
            stack.translate(d.x, d.y, d.z);
            stack.mulPose(Axis.YP.rotation((float)Math.atan2(-d.x, -d.z)));
            if (f.hit.kind().pulls) {
                stack.scale(.59f, .59f, .59f);
                new BurstMesh(buffers.getBuffer(layer), stack.last(), purple)
                        .bottleVortex((t - 2)*1.30f);
            } else {
                new RiftOpeningMesh(buffers.getBuffer(layer), stack.last(), purple).open(t);
            }
            stack.popPose();
        }
        buffers.endBatch(layer);
    }
}
