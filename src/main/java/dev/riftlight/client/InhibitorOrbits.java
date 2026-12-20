package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.riftlight.RiftInhibitorEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** The glass, copper and Eye of Ender are baked into the chunk. Only the two moving frames live here. */
final class InhibitorOrbits implements BlockEntityRenderer<RiftInhibitorEntity> {
    private static final int PERIOD = 80;

    @Override
    public void render(RiftInhibitorEntity block, float partial, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        var level = block.getLevel();
        if (level == null) return;
        boolean sideways = block.getBlockState().getValue(BlockStateProperties.HORIZONTAL_AXIS) == Direction.Axis.X;
        draw(pose, buffers, level.getGameTime(), partial, sideways);
    }

    static void draw(PoseStack pose, MultiBufferSource buffers, long ticks, float partial, boolean sideways) {
        // Reduce the time before converting to float, so motion stays smooth in old saves.
        float phase = (Math.floorMod(ticks, PERIOD) + partial) * (Mth.TWO_PI / PERIOD);
        pose.pushPose();
        pose.translate(.5, .5, .5);
        pose.scale(.0625f, .0625f, .0625f);
        if (sideways) pose.mulPose(Axis.YP.rotationDegrees(90));
        var out = buffers.getBuffer(RiftLayers.LIGHT.current());
        // The two inclinations fit both frames inside the glass, including their corners.
        square(pose, out, 24 + 6*Mth.sin(phase), -21 + 5*Mth.cos(phase), phase*.5f + .1f, BLUE);
        square(pose, out, -27 + 6*Mth.cos(phase), 19 + 5*Mth.sin(phase), -phase*.5f + .72f, VIOLET);
        pose.popPose();
    }

    private static final int[] BLUE = {
            0xff1249bb, 0xff126fee, 0xff129bff, 0xff29bcff, 0xff53dcff, 0xff93f6ff
    };
    private static final int[] VIOLET = {
            0xff591bb4, 0xff8126dd, 0xffa63ffb, 0xffba5aff, 0xffd785ff, 0xfff0b8ff
    };

    // One model unit = one pixel on a 16x16 block. A six-pixel square with a four-pixel
    // aperture has twenty voxels. Emit only their exterior, including the inner walls.
    private static final int OUTER = 3;
    private static final int INNER = OUTER - 1;
    private static final float HALF_DEPTH = .5f;

    private static void square(PoseStack pose, VertexConsumer out, float yaw, float pitch,
                               float roll, int[] palette) {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.ZP.rotation(roll));
        for (int edge=0; edge<4; edge++) {
            var m=pose.last();
            for (int x=-OUTER; x<OUTER; x++) {
                int shade = x == -OUTER || x == INNER ? 5 : x == -INNER || x == INNER-1 ? 4 : 3;
                if (x < INNER) {
                    // One of the corners belongs to the following edge.
                    face(m,out,x, HALF_DEPTH,palette[shade]);
                    face(m,out,x,-HALF_DEPTH,palette[shade]);
                }
                wall(m,out,x,OUTER,palette[shade-2]);
                if (x >= -INNER && x < INNER) wall(m,out,x,INNER,palette[shade-3]);
            }
            pose.mulPose(Axis.ZP.rotationDegrees(90));
        }
        pose.popPose();
    }

    private static void face(PoseStack.Pose m, VertexConsumer out, int x, float z, int color) {
        put(m,out,x,  INNER,z,color);
        put(m,out,x+1,INNER,z,color);
        put(m,out,x+1,OUTER,z,color);
        put(m,out,x,  OUTER,z,color);
    }

    private static void wall(PoseStack.Pose m, VertexConsumer out, int x, int y, int color) {
        put(m,out,x,  y,-HALF_DEPTH,color);
        put(m,out,x+1,y,-HALF_DEPTH,color);
        put(m,out,x+1,y, HALF_DEPTH,color);
        put(m,out,x,  y, HALF_DEPTH,color);
    }

    private static void put(PoseStack.Pose m, VertexConsumer out, float x, float y, float z, int argb) {
        out.addVertex(m,x,y,z).setColor(argb).setUv(.5f,.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(m,0,0,1);
    }
}
