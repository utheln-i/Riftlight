package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.riftlight.RiftStalker;
import dev.riftlight.Riftlight;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class StalkerRenderer extends MobRenderer<RiftStalker, StalkerModel> {
    private record Skin(ResourceLocation base, RiftLayers glow) {}
    private static final Skin[][] LOOKS = new Skin[2][3];

    private static Skin skin(String path) {
        return new Skin(ResourceLocation.fromNamespaceAndPath(Riftlight.ID, path + ".png"),
                RiftLayers.emissive(ResourceLocation.fromNamespaceAndPath(Riftlight.ID, path + "_light.png")));
    }

    static {
        for (int kind = 0; kind < LOOKS.length; kind++) {
            for (int i = 0; i < 3; i++) {
                String path = StalkerVoid.path(i+1, kind==1);
                LOOKS[kind][i] = skin(path);
            }
        }
    }

    private static Skin look(RiftStalker mob) {
        int kind = mob.kind().randomOffset ? 1 : 0;
        return LOOKS[kind][mob.style()-1];
    }

    private StalkerRenderer(EntityRendererProvider.Context context) {
        super(context, new StalkerModel(context.bakeLayer(ModelLayers.CREEPER)), .48f);
        addLayer(new InnerLight());
    }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Riftlight.STALKER.get(), StalkerRenderer::new);
        event.registerEntityRenderer(Riftlight.RANDOM_STALKER.get(), StalkerRenderer::new);
    }

    @Override public ResourceLocation getTextureLocation(RiftStalker mob) { return look(mob).base(); }

    @Override
    public void render(RiftStalker mob, float yaw, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        super.render(mob, yaw, partial, stack, buffers, light);
        if (mob.charge(partial) > 0 && !mob.isInvisible()) {
            StalkerBurst.charge(mob, partial, entityRenderDispatcher.camera.getPosition(), stack, buffers);
        }
    }

    @Override
    protected void scale(RiftStalker mob, PoseStack pose, float partialTick) {
        float charge = mob.charge(partialTick);
        float swell = charge * charge * charge;
        float pulse = StalkerModel.pulse(charge);
        float width = 1 + .16f * swell + .034f * pulse;
        pose.scale(width, 1 + .10f * swell - .019f * pulse, width);
    }

    @Override
    protected float getWhiteOverlayProgress(RiftStalker mob, float partialTick) {
        float charge = mob.charge(partialTick);
        return .38f * StalkerModel.pulse(charge) + .19f * charge * charge * charge;
    }

    private final class InnerLight extends RenderLayer<RiftStalker, StalkerModel> {
        private InnerLight() { super(StalkerRenderer.this); }

        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, RiftStalker mob,
                           float step, float amount, float partial, float age, float yaw, float pitch) {
            if (mob.isInvisible()) return;
            float charge = mob.charge(partial);
            int frame = Math.floorMod(mob.tickCount/2 + mob.getId(), StalkerVoid.FRAMES);
            var vertices = buffers.getBuffer(look(mob).glow().current());
            var uv = new VertexConsumerWrapper(vertices) {
                @Override public VertexConsumer setUv(float u, float v) {
                    return super.setUv((u + frame % StalkerVoid.COLUMNS) / StalkerVoid.COLUMNS,
                            (v + frame / StalkerVoid.COLUMNS) / StalkerVoid.ROWS);
                }
            };
            getParentModel().renderToBuffer(pose, uv, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            StalkerCore.draw(getParentModel(), pose, buffers, mob, age, charge, entityRenderDispatcher.camera.getPosition());
        }
    }
}
