package dev.riftlight;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Operator commands for spawning and clearing rifts. */
@EventBusSubscriber(modid = Riftlight.ID)
public final class RiftCommands {
    private RiftCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var spawn = Commands.literal("spawn");
        for (var kind : RiftKind.values()) {
            spawn.then(Commands.literal(kind.id())
                    .executes(ctx -> create(ctx.getSource(), kind, null, -1))
                    .then(Commands.argument("target", DimensionArgument.dimension())
                            .executes(ctx -> create(ctx.getSource(), kind, DimensionArgument.getDimension(ctx, "target"), -1))
                            .then(Commands.argument("variant", IntegerArgumentType.integer(1, 3))
                                    .executes(ctx -> create(ctx.getSource(), kind, DimensionArgument.getDimension(ctx, "target"),
                                            IntegerArgumentType.getInteger(ctx, "variant") - 1)))));
        }
        event.getDispatcher().register(Commands.literal("riftlight").requires(source -> source.hasPermission(2))
                .then(spawn).then(Commands.literal("clear").executes(ctx -> {
                    var source = ctx.getSource();
                    Vec3 p = source.getPosition();
                    var rifts = source.getLevel().getEntitiesOfClass(RiftEntity.class, AABB.ofSize(p, 64, 64, 64),
                            rift -> rift.distanceToSqr(p) <= 32 * 32);
                    rifts.forEach(RiftEntity::discard);
                    source.sendSuccess(() -> Component.translatable("riftlight.cleared", rifts.size()), false);
                    return rifts.size();
                })));
    }

    private static int create(CommandSourceStack source, RiftKind kind, ServerLevel requested, int variant) {
        var level = source.getLevel();
        var targets = RiftConfig.destinations(level);
        if (targets.isEmpty() || (requested != null && !targets.contains(requested.dimension()))) {
            source.sendFailure(Component.translatable("riftlight.invalid"));
            return 0;
        }
        var dest = requested == null ? targets.get(level.random.nextInt(targets.size())) : requested.dimension();
        int index = variant == -1 ? level.random.nextInt(3) : variant;
        Vec3 base = source.getPosition().add(Vec3.directionFromRotation(0, source.getRotation().y).scale(5)).add(0, 0.125, 0);
        if (RiftInhibitorBlock.blocks(level, net.minecraft.core.BlockPos.containing(base))) {
            source.sendFailure(Component.translatable("riftlight.inhibited"));
            return 0;
        }
        if (!level.getWorldBorder().isWithinBounds(base.x, base.z)
                || !level.noCollision(AABB.ofSize(base.add(0, 1.25, 0), 1.8, 2.5, 1.8))
                || RiftEntity.spawn(level, base, kind, index, dest) == null) {
            source.sendFailure(Component.translatable("riftlight.blocked"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("riftlight.created", kind.id(), index + 1, dest.location().toString()), false);
        return 1;
    }
}
