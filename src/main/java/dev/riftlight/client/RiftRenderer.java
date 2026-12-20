package dev.riftlight.client;

import static dev.riftlight.client.RiftShape.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.riftlight.RiftKind;
import dev.riftlight.Riftlight;
import java.util.Arrays;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Geometry and materials for dimensional rifts. */
public final class RiftRenderer {
    private static final float HALF_DEPTH = 1.0f / 16; // 2 vanilla pixels from back to front
    private static final float STEP = 1.0f / SCALE;
    private static final int ROWS = FRAMES / COLUMNS;
    private static final int WHITE = 0xffffffff;
    private static final Art[][] ART = new Art[4][3];
    private static final RiftShape[] SHAPES = new RiftShape[6];
    private static final short[][][] EDGES = new short[6][FRAMES][];
    private static final int[] DX = {0, 1, 0, -1}, DY = {-1, 0, 1, 0};

    private record Art(RiftLayers body, RiftLayers fx) {}
    private RiftRenderer() {}

    private static ResourceLocation texture(String file) {
        return ResourceLocation.fromNamespaceAndPath(Riftlight.ID, "textures/rift/" + file + ".png");
    }

    private static Art art(int kind, int variant) {
        if (ART[kind][variant] == null) {
            String name = KINDS[kind] + "_" + (variant + 1);
            var body = RiftKind.values()[kind].pulls ? RiftLayers.surface(texture(name))
                    : RiftLayers.emissive(texture(name));
            ART[kind][variant] = new Art(body, RiftHalo.layer(texture(name + "_fx")));
        }
        return ART[kind][variant];
    }

    static void drawRift(PoseStack.Pose pose, MultiBufferSource buffers,
                         int kind, int variant, int frame, float visible) {
        // Clip the texture, extruded sides and glow together at the moving light front.
        float ceiling = visible >= 1 ? Float.POSITIVE_INFINITY : HEIGHT * STEP * (visible - .5f);
        Art art = art(kind, variant);
        VertexConsumer vc = buffers.getBuffer(art.body.current());
        float u0 = (float)(frame % COLUMNS) / COLUMNS, v0 = (float)(frame / COLUMNS) / ROWS;
        sheet(vc, pose, WIDTH, HEIGHT, u0, v0, -HALF_DEPTH, ceiling);
        for (short code : edges(style(kind, variant), frame)) {
            int x = (code >> 2) % WIDTH, y = (code >> 2) / WIDTH, side = code & 3;
            float u = u0 + (x + 0.5f) / (WIDTH * COLUMNS), v = v0 + (y + 0.5f) / (HEIGHT * ROWS);
            float left = (x - WIDTH / 2) * STEP, top = (HEIGHT / 2 - y) * STEP;
            float x1 = left + (side == 1 || side == 2 ? STEP : 0);
            float y1 = top - (side == 2 || side == 3 ? STEP : 0);
            float x2 = x1 - DY[side] * STEP, y2 = y1 - DX[side] * STEP;
            if (Math.min(y1,y2) > ceiling) continue;
            y1 = Math.min(ceiling, y1);
            y2 = Math.min(ceiling, y2);
            int tint = side == 0 ? 0xffd4eaff : 0xff9984db;
            point(vc, pose, x1,y1, HALF_DEPTH, u,v,tint);
            point(vc, pose, x1,y1,-HALF_DEPTH, u,v,tint);
            point(vc, pose, x2,y2,-HALF_DEPTH, u,v,tint);
            point(vc, pose, x2,y2, HALF_DEPTH, u,v,tint);
        }
        sheet(vc, pose, WIDTH, HEIGHT, u0, v0, HALF_DEPTH, ceiling);
        if (RiftShaders.active()) {
            RiftHalo.queue(art.fx.withPack(), pose, u0, v0, HALF_DEPTH + .001f, ceiling);
            return;
        }
        sheet(buffers.getBuffer(art.fx.plain()), pose, HALO, HALO, u0, v0, HALF_DEPTH + 0.001f, ceiling);
        if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(art.fx.plain());
    }

    /** One quad per exposed texel edge, only generated once for each requested shape/frame.
     * Both colourways share this contour. Encoded as [row-major index | 2-bit direction]. */
    private static short[] edges(int style, int frame) {
        if (EDGES[style][frame] != null) return EDGES[style][frame];
        if (SHAPES[style] == null) SHAPES[style] = new RiftShape(style);
        var mask = SHAPES[style].mask(frame);
        short[] list = new short[512];
        int count = 0;
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
            if (!mask[y][x]) continue;
            for (int side = 0; side < 4; side++) {
                int nx = x + DX[side], ny = y + DY[side];
                if (nx < 0 || nx >= WIDTH || ny < 0 || ny >= HEIGHT || !mask[ny][nx]) {
                    if (count == list.length) list = Arrays.copyOf(list, count * 2);
                    list[count++] = (short) (((y * WIDTH + x) << 2) | side);
                }
            }
        }
        return EDGES[style][frame] = Arrays.copyOf(list, count);
    }

    private static void sheet(VertexConsumer vc, PoseStack.Pose pose, int w, int h, float u, float v, float z, float ceiling) {
        float x = w * STEP / 2, y = h * STEP / 2;
        float du = 1f / COLUMNS, dv = 1f / ROWS;
        float top = Math.min(y,ceiling);
        float topV = v + dv * ((y - top) / (2 * y));
        point(vc, pose, -x,top,z, u,   topV, WHITE);
        point(vc, pose, -x,-y,z, u,   v+dv, WHITE);
        point(vc, pose,  x,-y,z, u+du,v+dv, WHITE);
        point(vc, pose,  x,top,z, u+du,topV, WHITE);
    }

    private static void point(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z,
                              float u, float v, int color) {
        vc.addVertex(pose,x,y,z).setColor(color).setUv(u,v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose,0,0,1);
    }
}
