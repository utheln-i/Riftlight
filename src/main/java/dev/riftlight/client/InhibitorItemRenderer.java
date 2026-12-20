package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.riftlight.Riftlight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Reuse the world model and the two orbits for the held, dropped and inventory item. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class InhibitorItemRenderer extends BlockEntityWithoutLevelRenderer {
    private InhibitorItemRenderer(Minecraft mc) {
        super(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels());
    }

    @SubscribeEvent
    public static void register(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            private InhibitorItemRenderer renderer;

            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new InhibitorItemRenderer(Minecraft.getInstance());
                return renderer;
            }
        }, Riftlight.INHIBITOR_ITEM.get());
    }

    @Override
    public void renderByItem(ItemStack item, ItemDisplayContext view, PoseStack pose,
                             MultiBufferSource buffers, int light, int overlay) {
        var mc = Minecraft.getInstance();
        mc.getBlockRenderer().renderSingleBlock(Riftlight.INHIBITOR.get().defaultBlockState(), pose,
                buffers, light, overlay, ModelData.EMPTY, null);
        long ticks = mc.level==null ? 0 : mc.level.getGameTime();
        InhibitorOrbits.draw(pose, buffers, ticks, mc.getTimer().getGameTimeDeltaPartialTick(false), false);
    }
}
