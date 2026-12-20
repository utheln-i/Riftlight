package dev.riftlight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.riftlight.Riftlight;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Keep soft light out of the opaque entity and shadow passes. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
final class RiftHalo {
    private record Glow(RenderType layer, PoseStack.Pose pose, float u, float v, float z, float ceiling,
                        float distance) {}
    private static final List<Glow> GLOWS = new ArrayList<>();
    private static final Comparator<Glow> FAR_FIRST = Comparator.comparingDouble(Glow::distance).reversed();
    private static boolean collecting;

    private RiftHalo() {}

    // Geometry comes from both the entity and particle stages. Accumulate it once, independently
    // of Iris's world buffers, and submit all the gradients in one draw after world compositing.
    private static final RenderType LAYER = RenderType.create("riftlight_glow",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 65536, false, false,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionColorShader))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));
    private static ByteBufferBuilder storage;
    private static BufferBuilder pending;

    static BufferBuilder burstBuffer() {
        if (pending == null) {
            if (storage == null) storage = new ByteBufferBuilder(LAYER.bufferSize());
            pending = new BufferBuilder(storage, LAYER.mode(), LAYER.format());
        }
        return pending;
    }

    static boolean collectingEntities() {
        return collecting;
    }

    static RiftLayers layer(ResourceLocation texture) {
        var state = RenderType.CompositeState.builder()
                .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexShader))
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                .setCullState(RenderStateShard.NO_CULL)
                .createCompositeState(false);
        var halo = RenderType.create("riftlight_halo", DefaultVertexFormat.POSITION_TEX,
                VertexFormat.Mode.QUADS, 256, false, false, state);
        return new RiftLayers(NeoForgeRenderTypes.getUnlitTranslucent(texture, false), halo);
    }

    static void queue(RenderType layer, PoseStack.Pose pose, float u, float v, float z, float ceiling) {
        if (!collecting) return;
        var m = pose.pose();
        float d = m.m30()*m.m30() + m.m31()*m.m31() + m.m32()*m.m32();
        GLOWS.add(new Glow(layer, pose.copy(), u, v, z, ceiling, d));
    }

    @SubscribeEvent
    public static void stage(RenderLevelStageEvent event) {
        var stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
            RiftShaders.update();
            GLOWS.clear();
            collecting = RiftShaders.active();
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            collecting = false;
        } else if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL && (pending != null || !GLOWS.isEmpty())) {
            finish(event);
        }
    }

    // At AFTER_LEVEL the camera matrix has already been popped. Depth still contains the
    // world, so walls occlude the light without the light itself hiding anything behind it.
    private static void finish(RenderLevelStageEvent event) {
        var view = RenderSystem.getModelViewStack();
        view.pushMatrix().mul(event.getModelViewMatrix());
        RenderSystem.applyModelViewMatrix();
        try {
            if (GLOWS.size() > 1) GLOWS.sort(FAR_FIRST);
            for (Glow g : GLOWS) draw(g);
            if (pending != null) {
                var mesh = pending.build();
                if (mesh != null) LAYER.draw(mesh);
            }
        } finally {
            pending = null;
            GLOWS.clear();
            view.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private static void draw(Glow g) {
        float size = RiftShape.HALO / (2f * RiftShape.SCALE);
        float top = Math.min(size, g.ceiling);
        float u1 = g.u + 1f / RiftShape.COLUMNS;
        float dv = (float)RiftShape.COLUMNS / RiftShape.FRAMES;
        float vt = g.v + dv * ((size - top) / (2 * size));
        var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        b.addVertex(g.pose,-size,top,g.z).setUv(g.u,vt);
        b.addVertex(g.pose,-size,-size,g.z).setUv(g.u,g.v+dv);
        b.addVertex(g.pose,size,-size,g.z).setUv(u1,g.v+dv);
        b.addVertex(g.pose,size,top,g.z).setUv(u1,vt);
        g.layer.draw(b.buildOrThrow());
    }
}
