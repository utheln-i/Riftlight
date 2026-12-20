package dev.riftlight;

import java.util.function.Consumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;

/** A vanilla uncharged creeper's damage field, without world destruction or an explosion impulse. */
final class RiftBlast {
    static final float VANILLA_POWER = 3.0f;
    static final float POWER = VANILLA_POWER * .5f;
    static final float RADIUS = VANILLA_POWER * 2;
    private static final float DAMAGE_SCALE = POWER / VANILLA_POWER;
    private static final ExplosionDamageCalculator DAMAGE = new ExplosionDamageCalculator();

    // On level ground, two 0.6-wide bodies touching opposite sides of a full block are
    // 1.6 blocks apart. At most two of the five vanilla sample heights can see over it.
    // This conservative bound exceeds the 0.5 HP hit at the very edge of the blast.
    private static final double COVER_IMPACT = (1 - 1.6 / RADIUS) * (2.0 / 5.0);
    static final float THRESHOLD = DAMAGE_SCALE * (float) (1 + 3.5 * RADIUS * COVER_IMPACT * (1 + COVER_IMPACT));

    private RiftBlast() {}

    // The calculator traces from the feet through Explosion.getSeenPercent. Never call
    // explode() or finalizeExplosion(): only nearby players receive the normal hurt call.
    private static Explosion field(RiftStalker mob) {
        return new Explosion(mob.level(), mob, mob.getX(), mob.getY(), mob.getZ(),
                VANILLA_POWER, false, Explosion.BlockInteraction.KEEP);
    }

    static void hitPlayers(RiftStalker mob, ServerLevel level, Consumer<ServerPlayer> transfer) {
        var blast = field(mob);
        var source = Explosion.getDefaultDamageSource(level, mob);
        for (var player : level.getPlayers(p -> p.isAlive() && !p.isSpectator() && !p.hasDisconnected()
                && p.distanceToSqr(mob) <= RADIUS * RADIUS)) {
            float raw = DAMAGE_SCALE * DAMAGE.getEntityDamageAmount(blast, player);
            float health = player.getHealth(), absorption = player.getAbsorptionAmount();
            if (player.hurt(source, raw) && raw > THRESHOLD && player.isAlive()
                    && player.level() == level && !player.isChangingDimension() && !player.hasDisconnected()
                    && (player.getHealth() < health || player.getAbsorptionAmount() < absorption)) {
                transfer.accept(player);
            }
        }
    }
}
