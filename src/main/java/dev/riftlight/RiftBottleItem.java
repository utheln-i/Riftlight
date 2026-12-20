package dev.riftlight;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.core.Position;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Same arc, inaccuracy, gravity and dispenser parameters as a splash potion. */
public final class RiftBottleItem extends Item implements ProjectileItem {
    final RiftKind kind;

    public RiftBottleItem(RiftKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (level instanceof ServerLevel world) {
            if (!RiftConfig.canSpawn(world) || RiftConfig.destinations(world).isEmpty()) {
                player.displayClientMessage(Component.translatable("riftlight.bottle_unavailable"), true);
                return InteractionResultHolder.fail(held);
            }
            var thrown = new ThrownRiftBottle(world, player, held);
            thrown.shootFromRotation(player, player.getXRot(), player.getYRot(), -20f, .5f, 1f);
            if (!world.addFreshEntity(thrown)) return InteractionResultHolder.fail(held);
        }
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SPLASH_POTION_THROW,
                SoundSource.PLAYERS, .5f, .4f / (level.random.nextFloat() * .4f + .8f));
        player.awardStat(Stats.ITEM_USED.get(this));
        held.consume(1, player);
        return InteractionResultHolder.sidedSuccess(held, level.isClientSide);
    }

    @Override
    public Projectile asProjectile(Level level, Position pos, ItemStack stack, Direction direction) {
        var bottle = new ThrownRiftBottle(Riftlight.BOTTLE.get(), level);
        bottle.setPos(pos.x(), pos.y(), pos.z());
        bottle.setItem(stack);
        return bottle;
    }

    @Override
    public DispenseConfig createDispenseConfig() {
        return DispenseConfig.builder().uncertainty(DispenseConfig.DEFAULT.uncertainty() * .5f)
                .power(DispenseConfig.DEFAULT.power() * 1.25f).build();
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable(kind.pulls ? "riftlight.throw_black_hole" : "riftlight.throw_rift")
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(kind.randomOffset ? "riftlight.offset_random" : "riftlight.offset_normal")
                .withStyle(kind.randomOffset ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA));
    }
}
