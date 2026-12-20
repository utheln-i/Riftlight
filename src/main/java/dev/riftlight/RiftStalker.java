package dev.riftlight;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.AvoidEntityGoal;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Ocelot;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityEvent;

public final class RiftStalker extends Monster {
    private static final int CHARGE_TICKS = 30;
    private static final double ARM_RADIUS = 3, FUSE_HOLD_RADIUS = 4;
    private static final byte BURST = 82, PRIME = 83, DISARM = 84;
    private static final EntityDataAccessor<Integer> CHARGE =
            SynchedEntityData.defineId(RiftStalker.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STYLE =
            SynchedEntityData.defineId(RiftStalker.class, EntityDataSerializers.INT);
    // These values are stored in entity NBT. The crown is kept for legacy saves and explicit summons.
    public static final int ECLIPSE = 1, SHARD = 2, CROWN = 3;

    private boolean ignited, pursuing;
    private int previousCharge, currentCharge;

    public RiftStalker(EntityType<? extends RiftStalker> type, Level level) {
        super(type, level);
        // Roll once on the server for both monster types, including spawn eggs and plain summons.
        // SynchedEntityData carries the result to all clients. Saved or explicit NBT wins on load.
        if (!level.isClientSide) setStyle(random.nextBoolean() ? ECLIPSE : SHARD);
    }

    public RiftKind kind() {
        return getType() == Riftlight.RANDOM_STALKER.get() ? RiftKind.RANDOM_BLACK_HOLE : RiftKind.BLACK_HOLE;
    }

    public int style() {
        return entityData.get(STYLE);
    }

    public void setStyle(int style) {
        entityData.set(STYLE, style >= ECLIPSE && style <= CROWN ? style : SHARD);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 20)
                .add(Attributes.MOVEMENT_SPEED, .245).add(Attributes.FOLLOW_RANGE, 20);
    }

    public static boolean canSpawn(EntityType<RiftStalker> type, ServerLevelAccessor level,
                                   MobSpawnType reason, BlockPos pos, RandomSource random) {
        if (!Monster.checkMonsterSpawnRules(type, level, reason, pos, random)) return false;
        if (reason != MobSpawnType.NATURAL && reason != MobSpawnType.CHUNK_GENERATION) return true;
        var biome = level.getBiome(pos);
        ServerLevel world = level.getLevel();
        return world.dimension() == Level.OVERWORLD && !biome.is(Biomes.MUSHROOM_FIELDS)
                && !biome.is(Biomes.DEEP_DARK) && RiftConfig.canSpawn(world)
                && !RiftConfig.destinations(world).isEmpty();
    }

    @Override
    public int getMaxSpawnClusterSize() {
        return 1;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Cat.class, 6, 1.1, 1.35));
        goalSelector.addGoal(1, new AvoidEntityGoal<>(this, Ocelot.class, 6, 1.1, 1.35));
        goalSelector.addGoal(2, new PursueGoal());
        goalSelector.addGoal(3, new WaterAvoidingRandomStrollGoal(this, .85));
        goalSelector.addGoal(4, new LookAtPlayerGoal(this, Player.class, 8));
        goalSelector.addGoal(5, new RandomLookAroundGoal(this));
        targetSelector.addGoal(0, new NearestAttackableTargetGoal<>(this, Player.class, true));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CHARGE, 0);
        builder.define(STYLE, SHARD);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putBoolean("Ignited", ignited);
        tag.putInt("ChargeTicks", entityData.get(CHARGE));
        tag.putInt("Style", style());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ignited = tag.getBoolean("Ignited");
        entityData.set(CHARGE, Mth.clamp(tag.getInt("ChargeTicks"), 0, CHARGE_TICKS - 1));
        if (tag.contains("Style", Tag.TAG_ANY_NUMERIC)) setStyle(tag.getInt("Style"));
    }

    public float charge(float partialTick) {
        return Mth.lerp(partialTick, (float) previousCharge, (float) currentCharge) / CHARGE_TICKS;
    }

    public void ignite() {
        ignited = true;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!stack.is(ItemTags.CREEPER_IGNITERS)) return super.mobInteract(player, hand);
        if (!level().isClientSide && !ignited) {
            ignite();
            playSound(stack.is(Items.FIRE_CHARGE) ? SoundEvents.FIRECHARGE_USE : SoundEvents.FLINTANDSTEEL_USE, 1, 1);
            if (stack.isDamageableItem()) stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            else stack.consume(1, player);
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public void tick() {
        super.tick();
        if (!isAlive()) return;
        if (level() instanceof ServerLevel server) {
            int ticks = entityData.get(CHARGE);
            boolean arming = ignited || (pursuing && isEffectiveAi() && canPrime());
            if (arming && ticks == 0) {
                server.broadcastEntityEvent(this, PRIME);
                gameEvent(GameEvent.PRIME_FUSE);
            }
            int next = arming ? ticks + 1 : Math.max(0, ticks - 1);
            if (ticks > 0 && next == 0) server.broadcastEntityEvent(this, DISARM);
            entityData.set(CHARGE, next);
            if (next == CHARGE_TICKS) burst(server);
        }
        previousCharge = currentCharge;
        currentCharge = entityData.get(CHARGE);
    }

    private boolean canPrime() {
        LivingEntity target = getTarget();
        if (!(target instanceof Player player) || !player.isAlive() || player.isSpectator() || player.isCreative()) return false;
        double radius = entityData.get(CHARGE) > 0 ? FUSE_HOLD_RADIUS : ARM_RADIUS;
        return withinRange(player, radius) && getSensing().hasLineOfSight(player);
    }

    private boolean withinRange(Player player, double radius) {
        return getBoundingBox().getCenter().distanceToSqr(player.getBoundingBox().getCenter()) <= radius * radius;
    }

    private void burst(ServerLevel level) {
        Vec3 center = getBoundingBox().getCenter();
        if (RiftInhibitorBlock.blocks(level, blockPosition())) {
            playSound(SoundEvents.AMETHYST_BLOCK_BREAK, 1f, .65f);
            gameEvent(GameEvent.EXPLODE);
            discard();
            return;
        }
        level.broadcastEntityEvent(this, BURST);
        gameEvent(GameEvent.EXPLODE);

        // Open one actual hole even if nobody was in range. It owns the destination for all travellers.
        RiftEntity hole = RiftEntity.spawnBurst(level, position(), kind(), getId());
        RiftBlast.hitPlayers(this, level, player -> RiftTravel.burst(player, center, hole));
        discard();
    }

    @Override
    public void handleEntityEvent(byte event) {
        if (event == BURST) {
            if (level().isClientSide) NeoForge.EVENT_BUS.post(new Burst(this));
        } else if (event == PRIME || event == DISARM) {
            if (level().isClientSide) NeoForge.EVENT_BUS.post(new Fuse(this, event == PRIME));
        } else super.handleEntityEvent(event);
    }

    public static final class Fuse extends EntityEvent {
        public final boolean started;
        private Fuse(RiftStalker mob, boolean started) { super(mob); this.started = started; }
        @Override public RiftStalker getEntity() { return (RiftStalker) super.getEntity(); }
    }

    /** Local visual and audio cue. No rendering code on the server. */
    public static final class Burst extends EntityEvent {
        private Burst(RiftStalker mob) { super(mob); }
        @Override public RiftStalker getEntity() { return (RiftStalker) super.getEntity(); }
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.PHANTOM_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.PHANTOM_DEATH;
    }

    private final class PursueGoal extends Goal {
        private int repath;

        PursueGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return getTarget() instanceof Player player && player.isAlive() && canAttack(player)
                    && !player.isCreative() && !player.isSpectator();
        }

        @Override
        public void start() {
            pursuing = true;
            repath = 0;
        }

        @Override
        public void stop() {
            pursuing = false;
            getNavigation().stop();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            LivingEntity target = getTarget();
            if (target == null) return;
            getLookControl().setLookAt(target, 30, 30);
            if (ignited || canPrime()) {
                getNavigation().stop();
                repath = 0;
            } else if (--repath <= 0) {
                getNavigation().moveTo(target, 1.1);
                repath = 8;
            }
        }
    }
}
