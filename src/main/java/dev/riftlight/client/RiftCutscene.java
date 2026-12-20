package dev.riftlight.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.riftlight.RiftEntity;
import dev.riftlight.RiftKind;
import dev.riftlight.RiftProtocol;
import dev.riftlight.Riftlight;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** One local view, independent of the LocalPlayer replaced by vanilla on dimension changes. */
@EventBusSubscriber(modid = Riftlight.ID, value = Dist.CLIENT)
public final class RiftCutscene {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(Riftlight.ID, "dynamic/passage");
    private static final int OPEN_MS = RiftProtocol.OPEN_TICKS * 50;
    private enum Stage { IDLE, ENTER, WAIT, EXIT, CANCEL }

    private static Stage stage = Stage.IDLE;
    private static int trip;
    private static RiftKind kind;
    private static ResourceKey<Level> source;
    private static long firstFrame, stageStart, lastFrame;
    private static Stage paintedStage;
    private static float progress, reverseFrom;
    private static RiftField field;
    private static DynamicTexture texture;
    private static PassageAmbience ambience;

    private RiftCutscene() {}

    public static String stage() { return stage.name().toLowerCase(Locale.ROOT); }
    public static float progress() { return progress; }
    public static boolean locksInput() {
        return stage == Stage.ENTER || stage == Stage.WAIT || (stage == Stage.EXIT && progress < 0.65f);
    }

    // The camera can end up between the front and back faces of the source portal.
    // Keep the view through the cutscene's transparent pixels clear only for this traveller.
    static boolean hidesNearPortal(RiftEntity rift, Vec3 eye) {
        if (stage == Stage.IDLE || stage == Stage.EXIT || rift.level().dimension() != source
                || rift.kind() != kind) return false;
        double dx = eye.x - rift.getX(), dz = eye.z - rift.getZ();
        return dx * dx + dz * dz < 1.15 * 1.15 && eye.y > rift.getY() - .5
                && eye.y < rift.getBoundingBox().maxY + .5;
    }

    public static void receive(RiftProtocol.Signal signal) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.player.isAlive()) {
            clear();
            return;
        }
        if (signal.phase() == RiftProtocol.Phase.ENTER) {
            stopAmbience();
            trip = signal.trip();
            kind = signal.kind();
            source = mc.level.dimension();
            firstFrame = stageStart = -1;
            paintedStage = null;
            progress = 0;
            stage = Stage.ENTER;
            // Stop the initial walking drift on land. Leave falling and subsequent knockback intact.
            if (mc.player.onGround() && !mc.player.isPassenger())
                mc.player.setDeltaMovement(mc.player.getDeltaMovement().multiply(0, 1, 0));
            return;
        }
        if (signal.trip() != trip || (stage != Stage.ENTER && stage != Stage.WAIT)) return;
        if (signal.phase() == RiftProtocol.Phase.ARRIVE) {
            // Vanilla's dimension packet precedes ARRIVE. A server plugin may already have
            // sent us back to the source by the time this signal is handled.
            if (mc.level.dimension() == source) {
                clear();
                return;
            }
            stopAmbience();
            stage = Stage.EXIT;
        } else {
            if (firstFrame < 0 || mc.level.dimension() != source) {
                clear();
                return;
            }
            if (ambience != null) ambience.fadeOut();
            reverseFrom = progress;
            stage = Stage.CANCEL;
        }
        stageStart = -1;
        progress = 0;
    }

    private static boolean visible(Minecraft mc) {
        // Leave vanilla and modded loading screens, pause menus and resource reloads alone.
        return stage != Stage.IDLE && mc.screen == null && mc.getOverlay() == null && mc.level != null
                && mc.player != null && mc.player.isAlive();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void hand(RenderHandEvent event) {
        if (visible(Minecraft.getInstance())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interaction(InputEvent.InteractionKeyMappingTriggered event) {
        if (locksInput() && visible(Minecraft.getInstance())) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void render(RenderGuiEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (!visible(mc)) return;
        long now = Util.getMillis();
        if (stageStart < 0) {
            stageStart = now;
            if (stage == Stage.ENTER) {
                firstFrame = now;
                ambience = new PassageAmbience(kind);
                mc.getSoundManager().play(ambience);
            }
        }
        int duration = switch (stage) {
            case ENTER -> OPEN_MS;
            case CANCEL -> Math.max(100, Math.round(380 * reverseFrom));
            default -> 500;
        };
        progress = stage == Stage.WAIT ? 1 : Mth.clamp((now - stageStart) / (float) duration, 0, 1);
        if ((stage == Stage.EXIT || stage == Stage.CANCEL) && progress >= 1) {
            clear();
            return;
        }
        float aperture = stage == Stage.CANCEL ? reverseFrom * (1 - progress) : progress;
        event.setCanceled(true);
        draw(event.getGuiGraphics(), aperture, now);
        if (stage == Stage.ENTER && progress >= 1) {
            stage = Stage.WAIT;
            PacketDistributor.sendToServer(new RiftProtocol.Covered(trip));
        }
    }

    private static void draw(GuiGraphics gui, float aperture, long now) {
        int width = gui.guiWidth(), height = gui.guiHeight();
        float aspect = width / (float) Math.max(1, height);
        int h = Mth.clamp(Math.round(432 / Math.max(2, aspect)), 96, 216);
        int w = Mth.clamp(Math.round(h * aspect), 48, 640);
        boolean resized = field == null || field.width != w || field.height != h;
        if (resized) field = new RiftField(w, h);
        if (resized || texture == null) {
            texture = new DynamicTexture(w, h, false);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            paintedStage = null;
        }
        gui.flush();
        // Keep drawing every frame, but repaint at 60 Hz (40 Hz while waiting).
        // Always submit the fully covered frame before acknowledging the transfer.
        long frame = (now - stageStart) * (stage == Stage.WAIT ? 40L : 60L) / 1000;
        if (stage != paintedStage || frame != lastFrame || (stage == Stage.ENTER && progress >= 1)) {
            int[] pixels = field.paint(kind, (now - firstFrame) / 1000f, aperture, stage == Stage.EXIT);
            var image = texture.getPixels();
            for (int y = 0, i = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    image.setPixelRGBA(x, y, pixels[i++]);
            texture.upload();
            paintedStage = stage;
            lastFrame = frame;
        }
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            gui.setColor(1, 1, 1, 1);
            gui.blit(TEXTURE, 0, 0, width, height, 0f, 0f, w, h, w, h);
        } finally {
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (stage == Stage.IDLE) return;
        var mc = Minecraft.getInstance();
        // The respawn and ARRIVE packets may be processed on different ticks. A world change
        // alone must not discard WAIT. The server cancels transfers interrupted by other mods.
        // A waymark can mature after switching to spectator. The server sends CANCEL
        // for other routes, so never drop a valid return handshake on a mode change.
        if (mc.player == null || !mc.player.isAlive()) clear();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        field = null;
    }

    private static void stopAmbience() {
        if (ambience != null) {
            ambience.dispose();
            ambience = null;
        }
    }

    private static void clear() {
        stopAmbience();
        stage = Stage.IDLE;
        progress = 0;
        source = null;
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(TEXTURE);
            texture = null;
        }
    }
}
