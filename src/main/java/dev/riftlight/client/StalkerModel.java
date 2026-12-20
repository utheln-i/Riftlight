package dev.riftlight.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.riftlight.RiftStalker;
import net.minecraft.client.model.CreeperModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.model.pipeline.VertexConsumerWrapper;

/** The stock skin rig supplies the silhouette, gaze and four-foot gait. */
final class StalkerModel extends CreeperModel<RiftStalker> {
    private final ModelPart head, body;
    private final ModelPart[] parts;

    StalkerModel(ModelPart root) {
        super(root);
        head = root.getChild("head");
        body = root.getChild("body");
        parts = root.getAllParts().toArray(ModelPart[]::new);
    }

    @Override
    public void renderToBuffer(PoseStack pose, VertexConsumer out, int light, int overlay, int color) {
        // InnerLight wraps the glow vertices to remap UVs. Match its vertex path on the skin
        // so Sodium can't round their coplanar positions differently and cause z-fighting.
        if (!(out instanceof VertexConsumerWrapper)) {
            out = new VertexConsumerWrapper(out) {};
        }
        super.renderToBuffer(pose, out, light, overlay, color);
    }

    @Override
    public void setupAnim(RiftStalker mob, float step, float speed, float age, float yaw, float pitch) {
        for (var part : parts) part.resetPose();
        super.setupAnim(mob, step, speed, age, yaw, pitch);
        float t = age + (mob.getId() & 15) * 13f;
        float charge = mob.charge(Mth.clamp(age - mob.tickCount, 0, 1));
        float walk = Mth.clamp(speed * 1.6f, 0, 1);
        float idle = (1 - walk) * (1 - charge);
        float breath = Mth.sin(t * .102f);
        float sway = walk * Mth.sin(step * .6662f);
        float beat = pulse(charge);

        // Keep the bottom of the torso at the leg pivots while the shoulders rise.
        float lift = .19f * breath * (1 - charge) + .25f * sway * sway
                - .57f * Mth.sin(charge * Mth.PI) + .28f * beat;
        head.y -= lift;
        body.y -= lift;
        body.yScale = 1 + lift / 12;
        body.xScale = body.zScale = 1 + .016f * breath + .07f * charge + .032f * beat;
        body.yRot += .048f * sway;
        head.xRot += .022f * breath * idle - .053f * charge + .02f * beat;
        float glance = Math.max(0, 3.8f * Mth.sin(.054f * t) - 2.8f);
        head.zRot += .085f * glance * idle + .03f * sway + .016f * charge * Mth.sin(2.1f * t);
        head.yRot += .035f * idle * Mth.sin(.076f * t);
    }

    static float pulse(float charge) {
        return charge * (.5f - .5f * Mth.cos(charge * (7 + charge * 13)));
    }
}
