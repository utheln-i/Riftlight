package dev.riftlight;

import dev.riftlight.client.BottleBloom;
import dev.riftlight.client.RiftCutscene;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Private travel transitions and one-shot, nearby bottle impacts. Decisions stay on the server. */
public final class RiftProtocol {
    public static final int OPEN_TICKS = 18;
    public enum Phase { ENTER, ARRIVE, CANCEL }

    private RiftProtocol() {}

    public record Signal(int trip, Phase phase, RiftKind kind) implements CustomPacketPayload {
        static final Type<Signal> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Riftlight.ID, "transition"));
        static final StreamCodec<ByteBuf, Signal> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Signal::trip,
                ByteBufCodecs.idMapper(i -> Phase.values()[i], Phase::ordinal), Signal::phase,
                ByteBufCodecs.idMapper(i -> RiftKind.values()[i], RiftKind::ordinal), Signal::kind,
                Signal::new);
        @Override public Type<Signal> type() { return TYPE; }

        void send(ServerPlayer player) {
            PacketDistributor.sendToPlayer(player, this);
        }
    }

    public record Covered(int trip) implements CustomPacketPayload {
        static final Type<Covered> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Riftlight.ID, "covered"));
        static final StreamCodec<ByteBuf, Covered> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Covered::trip, Covered::new);
        @Override public Type<Covered> type() { return TYPE; }
    }

    // The bottle is discarded on impact. Its entity may no longer be tracked by the time
    // the effect is drawn. A negative rift ID means the impact could not open a portal.
    public record Impact(Vec3 point, RiftKind kind, int riftId) implements CustomPacketPayload {
        static final Type<Impact> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Riftlight.ID, "impact"));
        private static final StreamCodec<ByteBuf, Vec3> POSITION = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
        static final StreamCodec<ByteBuf, Impact> CODEC = StreamCodec.composite(
                POSITION, Impact::point,
                ByteBufCodecs.idMapper(i -> RiftKind.values()[i], RiftKind::ordinal), Impact::kind,
                ByteBufCodecs.VAR_INT, Impact::riftId, Impact::new);
        @Override public Type<Impact> type() { return TYPE; }

        void send(ServerLevel level) {
            PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, 48, this);
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        // NeoForge dispatches on the main thread. Resolve the renderer only in the clientbound callback.
        var registrar = event.registrar("2");
        registrar.playToClient(Impact.TYPE, Impact.CODEC, (hit, context) -> BottleBloom.receive(hit));
        registrar.playToClient(Signal.TYPE, Signal.CODEC, (signal, context) -> RiftCutscene.receive(signal));
        registrar.playToServer(Covered.TYPE, Covered.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) RiftTravel.covered(player, packet.trip());
        });
    }
}
