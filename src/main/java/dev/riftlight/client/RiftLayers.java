package dev.riftlight.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.riftlight.Riftlight;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;

/** Cache the two material paths separately. A shader toggle doesn't rebuild entity renderers. */
record RiftLayers(RenderType plain, RenderType withPack) {
    private static final ResourceLocation WHITE = ResourceLocation.fromNamespaceAndPath(
            Riftlight.ID, "textures/entity/singularity/solid.png");
    static final RiftLayers SOLID = surface(WHITE);
    static final RiftLayers LIGHT = emissive(WHITE);
    // Only opaque strokes and rings use the pack's emissive material. Gradients go to RiftHalo.
    static final RiftLayers BURST = new RiftLayers(create(WHITE, false, false), LIGHT.withPack);

    RenderType current() {
        return RiftShaders.active() ? withPack : plain;
    }

    static RiftLayers emissive(ResourceLocation texture) {
        return layers(texture, false);
    }

    static RiftLayers surface(ResourceLocation texture) {
        return layers(texture, true);
    }

    private static RiftLayers layers(ResourceLocation texture, boolean material) {
        // Vanilla's "emissive" vertex shader still applies directional diffuse shading.
        // NeoForge's unlit shader preserves atlas colour at FULL_BRIGHT from every angle.
        return new RiftLayers(NeoForgeRenderTypes.getUnlitTranslucent(texture, false),
                create(texture, true, material));
    }

    private static RenderType create(ResourceLocation texture, boolean depth, boolean material) {
        var shader = !depth ? new RenderStateShard.ShaderStateShard(ClientHooks.ClientEvents::getEntityTranslucentUnlitShader)
                : material ? RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER
                : RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER;
        var state = RenderType.CompositeState.builder()
                .setShaderState(shader)
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                .setWriteMaskState(depth ? RenderStateShard.COLOR_DEPTH_WRITE : RenderStateShard.COLOR_WRITE)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setCullState(RenderStateShard.NO_CULL)
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(depth);
        return RenderType.create(material ? "riftlight_surface" : depth ? "riftlight_emissive" : "riftlight_burst",
                DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 65536, depth, false, state);
    }
}
