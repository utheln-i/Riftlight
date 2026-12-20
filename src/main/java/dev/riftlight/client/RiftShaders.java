package dev.riftlight.client;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import net.neoforged.fml.ModList;

/** Optional Iris API. Query once before the main entity pass, including after hot reloads. */
final class RiftShaders {
    private static final boolean INSTALLED = ModList.get().isLoaded("iris");
    private static Probe probe = INSTALLED ? connect() : null;
    private static boolean active;

    private record Probe(Object api, Method inUse) {}

    private RiftShaders() {}

    private static Probe connect() {
        try {
            Class<?> type = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            return new Probe(type.getMethod("getInstance").invoke(null), type.getMethod("isShaderPackInUse"));
        } catch (ReflectiveOperationException | LinkageError ex) {
            LogUtils.getLogger().warn("Iris API unavailable, using unlit rift materials", ex);
            return null;
        }
    }

    static void update() {
        if (probe == null) return;
        try {
            active = (boolean) probe.inUse.invoke(probe.api);
        } catch (ReflectiveOperationException ex) {
            active = false;
            probe = null;
            LogUtils.getLogger().warn("Could not query Iris, using unlit rift materials", ex);
        }
    }

    static boolean active() {
        return active;
    }
}
