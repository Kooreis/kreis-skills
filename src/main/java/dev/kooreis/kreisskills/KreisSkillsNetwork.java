package dev.kooreis.kreisskills;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

public final class KreisSkillsNetwork {
    private KreisSkillsNetwork() {}

    private static boolean initialized = false;

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        PayloadTypeRegistry.playS2C().register(ParryShakePayload.PACKET_ID, ParryShakePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ParryParticlesPayload.PACKET_ID, ParryParticlesPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BarrierStatePayload.PACKET_ID, BarrierStatePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(SkillBurstPayload.PACKET_ID, SkillBurstPayload.CODEC);
    }

    // region Reusable camera shake (Perception)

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

    // endregion

    // region Parry particles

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

            if (ServerPlayNetworking.canSend(source, ParryParticlesPayload.PACKET_ID)) {
                ServerPlayNetworking.send(source, payload);
            }
            for (var other : PlayerLookup.tracking(source)) {
                if (ServerPlayNetworking.canSend(other, ParryParticlesPayload.PACKET_ID)) {
                    ServerPlayNetworking.send(other, payload);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    // endregion

    // region Barrier state + generic skill bursts

    public enum BarrierEvent {
        SYNC,
        CAST,
        CONSUME
    }

    public enum BurstKind {
        BASH,
        BUFF,
        SLASH,
        ADVERSIO_ON,
        ADVERSIO_OFF
    }

    public static void broadcastBarrierState(ServerPlayerEntity source, int stacks, BarrierEvent event) {
        try {
            var payload = new BarrierStatePayload(source.getId(), stacks, event.ordinal());

            if (ServerPlayNetworking.canSend(source, BarrierStatePayload.PACKET_ID)) {
                ServerPlayNetworking.send(source, payload);
            }
            for (var other : PlayerLookup.tracking(source)) {
                if (ServerPlayNetworking.canSend(other, BarrierStatePayload.PACKET_ID)) {
                    ServerPlayNetworking.send(other, payload);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    public static void sendBashBurst(ServerPlayerEntity source) {
        broadcastBurst(source, BurstKind.BASH);
    }

    public static void sendBuffPulse(ServerPlayerEntity source) {
        broadcastBurst(source, BurstKind.BUFF);
    }

    public static void sendSlashBurst(ServerPlayerEntity source) {
        broadcastBurst(source, BurstKind.SLASH);
    }

    public static void sendAdversioState(ServerPlayerEntity source, boolean enabled) {
        broadcastBurst(source, enabled ? BurstKind.ADVERSIO_ON : BurstKind.ADVERSIO_OFF);
    }

    private static void broadcastBurst(ServerPlayerEntity source, BurstKind kind) {
        try {
            var payload = new SkillBurstPayload(source.getId(), kind.ordinal());

            if (ServerPlayNetworking.canSend(source, SkillBurstPayload.PACKET_ID)) {
                ServerPlayNetworking.send(source, payload);
            }
            for (var other : PlayerLookup.tracking(source)) {
                if (ServerPlayNetworking.canSend(other, SkillBurstPayload.PACKET_ID)) {
                    ServerPlayNetworking.send(other, payload);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    // endregion

    // region Payloads

    public record ParryShakePayload(
            float rotationAmplitude,
            float offsetAmplitude,
            float fovAmplitude,
            float speed,
            int durationTicks,
            int fadeInTicks,
            int fadeOutTicks
    ) implements CustomPayload {
        public static final Identifier ID = Identifier.of(KreisSkillsMod.MOD_ID, "parry_shake");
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

    public record ParryParticlesPayload(
            double ox, double oy, double oz,
            double fx, double fy, double fz,
            double rx, double ry, double rz,
            double ux, double uy, double uz,
            int kindOrdinal,
            float parriedDamage,
            long seed
    ) implements CustomPayload {
        public static final Identifier ID = Identifier.of(KreisSkillsMod.MOD_ID, "parry_particles");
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

    public record BarrierStatePayload(
            int entityId,
            int stacks,
            int eventOrdinal
    ) implements CustomPayload {
        public static final Identifier ID = Identifier.of(KreisSkillsMod.MOD_ID, "barrier_state");
        public static final CustomPayload.Id<BarrierStatePayload> PACKET_ID = new CustomPayload.Id<>(ID);
        public static final PacketCodec<RegistryByteBuf, BarrierStatePayload> CODEC =
                PacketCodec.of(BarrierStatePayload::write, BarrierStatePayload::read);

        @Override
        public Id<? extends CustomPayload> getId() {
            return PACKET_ID;
        }

        public void write(RegistryByteBuf buf) {
            buf.writeInt(entityId);
            buf.writeInt(stacks);
            buf.writeInt(eventOrdinal);
        }

        public static BarrierStatePayload read(RegistryByteBuf buf) {
            return new BarrierStatePayload(
                    buf.readInt(),
                    buf.readInt(),
                    buf.readInt()
            );
        }
    }

    public record SkillBurstPayload(
            int entityId,
            int burstOrdinal
    ) implements CustomPayload {
        public static final Identifier ID = Identifier.of(KreisSkillsMod.MOD_ID, "skill_burst");
        public static final CustomPayload.Id<SkillBurstPayload> PACKET_ID = new CustomPayload.Id<>(ID);
        public static final PacketCodec<RegistryByteBuf, SkillBurstPayload> CODEC =
                PacketCodec.of(SkillBurstPayload::write, SkillBurstPayload::read);

        @Override
        public Id<? extends CustomPayload> getId() {
            return PACKET_ID;
        }

        public void write(RegistryByteBuf buf) {
            buf.writeInt(entityId);
            buf.writeInt(burstOrdinal);
        }

        public static SkillBurstPayload read(RegistryByteBuf buf) {
            return new SkillBurstPayload(buf.readInt(), buf.readInt());
        }
    }

    // endregion
}
