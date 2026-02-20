package dev.kooreis.kreisparry;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

public final class KreisParryNetwork {
    private KreisParryNetwork() {}

    private static boolean initialized = false;

    public static void init() {
        if (initialized) {
            return;
        }
        initialized = true;

        PayloadTypeRegistry.playS2C().register(ParryShakePayload.PACKET_ID, ParryShakePayload.CODEC);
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
}
