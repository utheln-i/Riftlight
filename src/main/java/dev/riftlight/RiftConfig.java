package dev.riftlight;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class RiftConfig {
    public static final ModConfigSpec SPEC;
    static final ModConfigSpec.IntValue INTERVAL_SECONDS;
    static final ModConfigSpec.DoubleValue CHANCE;
    private static final Filter SOURCES;
    private static final Filter TARGETS;

    private enum Mode { BLACKLIST, WHITELIST }

    private record Filter(ModConfigSpec.EnumValue<Mode> mode,
                          ModConfigSpec.ConfigValue<List<? extends String>> dimensions) {
        boolean allows(ResourceKey<Level> dimension) {
            boolean listed = dimensions.get().contains(dimension.location().toString());
            return mode.get() == Mode.WHITELIST ? listed : !listed;
        }
    }

    static {
        var b = new ModConfigSpec.Builder();
        b.comment("裂隙自然生成。每名玩家单独计时，玩家或候选位置周围 32 格内已有两个裂隙或黑洞时，不再自然生成。").push("spawning");
        INTERVAL_SECONDS = b.comment("每次尝试之间的间隔，单位为游戏秒。")
                .defineInRange("intervalSeconds", 60, 1, 86400);
        CHANCE = b.comment("每次尝试的成功概率。设成 0 可关闭自然生成。")
                .defineInRange("chance", 0.10, 0.0, 1.0);
        SOURCES = filter(b, Mode.BLACKLIST, List.of());
        b.pop();

        b.comment("传送目的地。默认允许所有已启用的其他维度，包括模组维度。无可用目标时不生成。").push("destinations");
        TARGETS = filter(b, Mode.BLACKLIST, List.of());
        b.pop();
        SPEC = b.build();
    }

    private static Filter filter(ModConfigSpec.Builder b, Mode mode, List<String> defaults) {
        return new Filter(
                b.comment("BLACKLIST 排除所列维度，WHITELIST 仅允许所列维度。").defineEnum("mode", mode),
                b.comment("维度 ID 列表，例如 [\"minecraft:overworld\", \"modid:dimension\"]。")
                        .defineListAllowEmpty("dimensions", defaults, () -> "minecraft:overworld", RiftConfig::isDimensionId));
    }

    private static boolean isDimensionId(Object entry) {
        if (!(entry instanceof String id)) return false;
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key != null && !key.getPath().isEmpty() && key.toString().equals(id);
    }

    public static boolean canSpawn(ServerLevel level) {
        return level.getServer().isLevelEnabled(level) && SOURCES.allows(level.dimension());
    }

    public static List<ResourceKey<Level>> destinations(ServerLevel from) {
        List<ResourceKey<Level>> result = new ArrayList<>();
        for (ServerLevel level : from.getServer().getAllLevels()) {
            if (level != from && from.getServer().isLevelEnabled(level) && TARGETS.allows(level.dimension())) result.add(level.dimension());
        }
        return result;
    }

    private RiftConfig() {}
}
