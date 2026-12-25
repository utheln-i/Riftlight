package dev.riftlight.client;

import dev.riftlight.RiftEntity;
import dev.riftlight.RiftGravity;
import dev.riftlight.Riftlight;
import net.minecraft.client.player.Input;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

/** Runs once after the local movement input is sampled and before vanilla adds it to velocity. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class PlayerPull {
    private static final double RANGE = RiftGravity.RANGE;
    private static final double CAPTURE = RiftGravity.CAPTURE;
    private static final double ENTRY = 0.91; // 0.61 radius plus half the standard player width
    private static final double RESIST_START = 4.2;

    private PlayerPull() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onInput(MovementInputUpdateEvent event) {
        Player p = event.getEntity();
        if (!p.isLocalPlayer() || !p.isAlive() || p.isSpectator() || p.isSleeping()) return;
        if (RiftCutscene.locksInput()) {
            Input input = event.getInput();
            input.leftImpulse = input.forwardImpulse = 0;
            input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
            p.setSprinting(false);
            return;
        }
        // Keep occupied vehicles together until everyone dismounts.
        if (p.isPassenger() || p.isVehicle() || !p.isControlledByLocalInstance()) return;
        var holes = p.level().getEntitiesOfClass(RiftEntity.class, p.getBoundingBox().inflate(RANGE),
                RiftEntity::pullsLocalPlayer);
        // Overlapping manually spawned holes should not compound the drift or input damping.
        Vec3 nearest = null;
        double best = RANGE * RANGE;
        for (RiftEntity hole : holes) {
            Vec3 offset = RiftGravity.offset(hole, p);
            if (offset.lengthSqr() < best) {
                nearest = offset;
                best = offset.lengthSqr();
            }
        }
        if (nearest != null && best > 1.0e-10) apply(p, event.getInput(), nearest, Math.sqrt(best));
    }

    private static void apply(Player player, Input input, Vec3 offset, double distance) {
        Vec3 inward = offset.scale(1 / distance);
        double t = Mth.clamp((RESIST_START - distance) / (RESIST_START - CAPTURE), 0, 1);
        double grip = t * t * (3 - 2 * t);
        Vec3 v = player.getDeltaMovement();
        double radial = v.dot(inward);
        double speed;
        if (distance <= CAPTURE) {
            // Grip is complete here, so the old per-tick acceleration limit would cap
            // the inner curve at 2.04 blocks/s. Match both the value and slope at 3 m.
            double core = Mth.clamp((CAPTURE - distance) / (CAPTURE - ENTRY), 0, 1);
            double slope = 0.050 * (CAPTURE - ENTRY) / (RANGE - CAPTURE);
            double ramp = core * core;
            double drift = 0.050 + slope * core + (3.5 / 20.0 - 0.050 - slope) * ramp;
            speed = Math.min(drift, distance * 0.65);
        } else {
            double field = Mth.clamp((RANGE - distance) / (RANGE - CAPTURE), 0, 1);
            double drift = 0.050 * field;
            double acceleration = 0.012 * field + 0.090 * field * field;
            double remaining = radial * (1 - grip);
            speed = Math.max(remaining, Math.min(drift, remaining + acceleration));
        }
        Vec3 tangent = v.subtract(inward.scale(radial));
        Vec3 next = tangent.multiply(1 - 0.28 * grip, 1, 1 - 0.28 * grip).add(inward.scale(speed));
        player.setDeltaMovement(next);
        if (grip > 0) resistOutward(player, input, inward, grip);
    }

    private static void resistOutward(Player player, Input input, Vec3 inward, double grip) {
        // Project onto the player's left/forward axes. Keep strafing, jump and inward input.
        float angle = player.getYRot() * Mth.DEG_TO_RAD;
        double sin = Mth.sin(angle), cos = Mth.cos(angle);
        double left = -(inward.x * cos + inward.z * sin);
        double forward = inward.x * sin - inward.z * cos;
        double outward = input.leftImpulse * left + input.forwardImpulse * forward;
        if (outward <= 0) return;
        double resistance = 0.96 * grip * outward;
        // Vanilla checks for 0.8 forward input *after* this event to start a sprint.
        // If damping would hide that intent, oppose the equivalent walking impulse
        // instead. Vanilla can still decide if the player may start sprinting.
        if (player.onGround() && !player.isSprinting() && input.forwardImpulse >= 0.8f
                && input.forwardImpulse - resistance * forward < 0.8 && !player.isUsingItem()
                && !player.isInWater() && !player.isInLava() && !player.getAbilities().flying) {
            var pos = player.getBlockPosBelowThatAffectsMyMovement();
            double friction = player.level().getBlockState(pos).getFriction(player.level(), pos, player);
            double scale = Math.min(0.98, 1 / Math.hypot(input.leftImpulse, input.forwardImpulse));
            double counter = resistance * scale * player.getSpeed() * Math.pow(0.6 / Math.max(0.1, friction), 3);
            player.setDeltaMovement(player.getDeltaMovement().add(inward.x * counter, 0, inward.z * counter));
            return;
        }
        input.leftImpulse -= (float) (resistance * left);
        input.forwardImpulse -= (float) (resistance * forward);
    }
}
