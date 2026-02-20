package dev.kooreis.kreisparry;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;

public class KreisParryClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        // Ensure payload type is registered client-side
        KreisParryNetwork.init();

        ClientPlayNetworking.registerGlobalReceiver(KreisParryNetwork.ParryShakePayload.PACKET_ID, (packet, context) -> {
            context.client().execute(() -> {
                if (!FabricLoader.getInstance().isModLoaded("perception")) {
                    return;
                }

                var client = MinecraftClient.getInstance();
                var player = client.player;
                if (player == null) {
                    return;
                }

                // Perception integration is optional ("recommends" in fabric.mod.json),
                // so we avoid hard-linking Perception classes here. Reflection keeps
                // the mod from crashing if Perception isn't present.
                PerceptionCompat.tryShake(
                        player,
                        packet.rotationAmplitude(),
                        packet.offsetAmplitude(),
                        packet.fovAmplitude(),
                        packet.speed(),
                        packet.durationTicks(),
                        packet.fadeInTicks(),
                        packet.fadeOutTicks()
                );
            });
        });
    }
}
