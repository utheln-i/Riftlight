package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.riftlight.RiftEntity;
import dev.riftlight.Riftlight;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class RiftEntityRenderer extends EntityRenderer<RiftEntity> {
    private RiftEntityRenderer(EntityRendererProvider.Context context) { super(context); }

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Riftlight.RIFT.get(), RiftEntityRenderer::new);
        event.registerEntityRenderer(Riftlight.BOTTLE.get(), ThrownItemRenderer::new);
        event.registerBlockEntityRenderer(Riftlight.INHIBITOR_ENTITY.get(), context -> new InhibitorOrbits());
    }

    @Override
    public ResourceLocation getTextureLocation(RiftEntity rift) {
        String name = RiftShape.KINDS[rift.kind().ordinal()] + "_" + (rift.variant() + 1);
        return ResourceLocation.fromNamespaceAndPath(Riftlight.ID, "textures/rift/" + name + ".png");
    }

    @Override
    public void render(RiftEntity rift, float yaw, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        var eye = entityRenderDispatcher.camera.getPosition();
        if (RiftCutscene.hidesNearPortal(rift, eye)) return;
        int frame = Math.floorMod(rift.level().getGameTime() + rift.getId(), RiftShape.FRAMES);
        stack.pushPose();
        try {
            stack.translate(0, rift.getBbHeight() / 2, 0);
            stack.mulPose(Axis.YP.rotation((float) Math.atan2(eye.x - rift.getX(), eye.z - rift.getZ())));
            float visible = 1;
            if (rift.fromBurst()) {
                float growth = StalkerBurst.opening(rift, partial);
                if (growth < 1) stack.scale(growth, growth, growth);
            } else {
                visible = BottleBloom.opening(rift, partial, stack);
                if (visible <= 0) return;
            }
            RiftRenderer.drawRift(stack.last(), buffers, rift.kind().ordinal(), rift.variant(), frame, visible);
        } finally {
            stack.popPose();
        }
    }
}
