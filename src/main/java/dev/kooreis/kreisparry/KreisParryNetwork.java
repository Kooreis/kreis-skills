package dev.kooreis.kreisparry;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public final class KreisParryNetwork {
    private KreisParryNetwork() {}

    private static boolean initialized = false;

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        PayloadTypeRegistry.playS2C().register(ParryShakePayload.PACKET_ID, ParryShakePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ParryParticlesPayload.PACKET_ID, ParryParticlesPayload.CODEC);
    }

    public static void sendParryShake(ServerPlayerEntity player,
                                     float rotationAmplitude,
                                     float offsetAmplitude,
                                     float fovAmplitude,
                                     float speed,
                                     int durationTicks,
                                     int fadeInTicks,
                                     int fadeOutTicks) {
        try {
            if (!ServerPlayNetworking.canSend(player, ParryShakePayload.PACKET_ID)) {
                return;
            }
            ServerPlayNetworking.send(player, new ParryShakePayload(
                    rotationAmplitude,
                    offsetAmplitude,
                    fovAmplitude,
                    speed,
                    durationTicks,
                    fadeInTicks,
                    fadeOutTicks
            ));
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public static void broadcastParryParticles(ServerPlayerEntity source,
                                              Vec3d origin,
                                              Vec3d forward,
                                              Vec3d right,
                                              Vec3d up,
                                              ParryKind kind,
                                              float parriedDamage,
                                              long seed) {
        try {
            var payload = new ParryParticlesPayload(
                    origin.x, origin.y, origin.z,
                    forward.x, forward.y, forward.z,
                    right.x, right.y, right.z,
                    up.x, up.y, up.z,
                    kind.ordinal(),
                    parriedDamage,
                    seed
            );

            // Send to the source player first
            if (ServerPlayNetworking.canSend(source, ParryParticlesPayload.PACKET_ID)) {
                ServerPlayNetworking.send(source, payload);
            }

            // And to tracking players
            for (var other : net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(source)) {
                if (ServerPlayNetworking.canSend(other, ParryParticlesPayload.PACKET_ID)) {
                    ServerPlayNetworking.send(other, payload);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    public record ParryShakePayload(
            float rotationAmplitude,
            float offsetAmplitude,
            float fovAmplitude,
            float speed,
            int durationTicks,
            int fadeInTicks,
            int fadeOutTicks
    ) implements CustomPayload {
        public static final Identifier ID = Identifier.of(KreisParryMod.MOD_ID, "parry_shake");
        public static final CustomPayload.Id<ParryShakePayload> PACKET_ID = new CustomPayload.Id<>(ID);
        public static final PacketCodec<RegistryByteBuf, ParryShakePayload> CODEC =
                PacketCodec.of(ParryShakePayload::write, ParryShakePayload::read);

        @Override
        public Id<? extends CustomPayload> getId() {
            return PACKET_ID;
        }

        public void write(RegistryByteBuf buf) {
            buf.writeFloat(rotationAmplitude);
            buf.writeFloat(offsetAmplitude);
            buf.writeFloat(fovAmplitude);
            buf.writeFloat(speed);
            buf.writeInt(durationTicks);
            buf.writeInt(fadeInTicks);
            buf.writeInt(fadeOutTicks);
        }

        public static ParryShakePayload read(RegistryByteBuf buf) {
            return new ParryShakePayload(
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt()
            );
        }
    }

    /**
     * Client-side particle burst parameters.
     *
     * We intentionally do NOT use vanilla particle packets for Spell Engine template particles.
     * Some modpacks/environments can error while encoding certain particle effects server-side.
     *
     * Clients reconstruct the same deterministic "math rays" burst from this payload.
     */
    public record ParryParticlesPayload(
            double ox, double oy, double oz,
            double fx, double fy, double fz,
            double rx, double ry, double rz,
            double ux, double uy, double uz,
            int kindOrdinal,
            float parriedDamage,
            long seed
    ) implements CustomPayload {
        public static final Identifier ID = Identifier.of(KreisParryMod.MOD_ID, "parry_particles");
        public static final CustomPayload.Id<ParryParticlesPayload> PACKET_ID = new CustomPayload.Id<>(ID);
        public static final PacketCodec<RegistryByteBuf, ParryParticlesPayload> CODEC =
                PacketCodec.of(ParryParticlesPayload::write, ParryParticlesPayload::read);

        @Override
        public Id<? extends CustomPayload> getId() {
            return PACKET_ID;
        }

        public void write(RegistryByteBuf buf) {
            buf.writeDouble(ox); buf.writeDouble(oy); buf.writeDouble(oz);
            buf.writeDouble(fx); buf.writeDouble(fy); buf.writeDouble(fz);
            buf.writeDouble(rx); buf.writeDouble(ry); buf.writeDouble(rz);
            buf.writeDouble(ux); buf.writeDouble(uy); buf.writeDouble(uz);
            buf.writeInt(kindOrdinal);
            buf.writeFloat(parriedDamage);
            buf.writeLong(seed);
        }

        public static ParryParticlesPayload read(RegistryByteBuf buf) {
            return new ParryParticlesPayload(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readInt(),
                    buf.readFloat(),
                    buf.readLong()
            );
        }
    }
}
