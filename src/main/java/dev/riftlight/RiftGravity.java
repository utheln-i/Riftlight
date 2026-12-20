package dev.riftlight;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class RiftGravity {
    public static final double RANGE = 8;
    public static final double CAPTURE = 3;

    private RiftGravity() {}

    static void pullEntities(RiftEntity rift, ServerLevel level) {
        for (Entity body : level.getEntities(rift, rift.getBoundingBox().inflate(RANGE))) {
            if (body instanceof RiftEntity || body instanceof Player || body instanceof HangingEntity ||
                    !body.isAlive() || body.isPassenger() || body.isVehicle() || rift.released(body)
                    || (!body.isControlledByLocalInstance() && !(body instanceof Mob mob && mob.isNoAi()))) continue;
            pull(rift, body);
        }
    }

    public static Vec3 offset(RiftEntity rift, Entity body) {
        Vec3 center = body.getBoundingBox().getCenter();
        // Pull toward a vertical segment so a grounded player isn't lifted indefinitely.
        double y = Mth.clamp(center.y, rift.getY() + 0.65, rift.getY() + 1.85);
        return new Vec3(rift.getX(), y, rift.getZ()).subtract(center);
    }

    /** Mobs, loose items and vehicles keep their original response. */
    public static void pull(RiftEntity rift, Entity body) {
        if (body.isSpectator()) return;
        Vec3 current = body.getDeltaMovement();
        Vec3 next = velocity(current, offset(rift, body));
        if (next != current) body.push(next.subtract(current));
    }

    static Vec3 velocity(Vec3 current, Vec3 offset) {
        double distance = offset.length();
        if (distance >= RANGE || distance < 1.0e-5) return current;
        Vec3 inward = offset.scale(1 / distance);
        double radial = current.dot(inward);
        double t = Mth.clamp((RANGE - distance) / (RANGE - CAPTURE), 0, 1);
        double speed = radial + 0.035*t + 0.19*t*t;
        // Capture moving objects in the inner three blocks.
        double lock = Mth.clamp((CAPTURE + 0.8 - distance) / 0.8, 0, 1);
        double minimum = 0.43 + 0.12 * Math.max(0, 1 - distance / CAPTURE);
        speed = Mth.lerp(lock, speed, Math.max(speed, minimum));
        speed = Math.min(speed, Math.min(distance * 0.68, 0.68));
        Vec3 tangent = current.subtract(inward.scale(radial));
        return tangent.scale(1 - 0.5*lock).add(inward.scale(speed));
    }
}
