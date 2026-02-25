package dev.kooreis.kreisparry;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.spell_engine.client.particle.TemplateParticleEffect;
import net.spell_engine.client.util.Color;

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

        ClientPlayNetworking.registerGlobalReceiver(KreisParryNetwork.ParryParticlesPayload.PACKET_ID, (packet, context) -> {
            context.client().execute(() -> {
                var client = MinecraftClient.getInstance();
                ClientWorld world = client.world;
                if (world == null) {
                    return;
                }

                var origin = new Vec3d(packet.ox(), packet.oy(), packet.oz());
                var forward = new Vec3d(packet.fx(), packet.fy(), packet.fz());
                var right = new Vec3d(packet.rx(), packet.ry(), packet.rz());
                var up = new Vec3d(packet.ux(), packet.uy(), packet.uz());

                ParryKind kind;
                try {
                    kind = ParryKind.values()[Math.max(0, Math.min(ParryKind.values().length - 1, packet.kindOrdinal()))];
                } catch (Throwable t) {
                    kind = ParryKind.MELEE;
                }

                spawnMathParryParticles(world, origin, forward, right, up, kind, packet.parriedDamage(), packet.seed());
            });
        });
    }

    private static void spawnMathParryParticles(ClientWorld world,
                                                Vec3d origin,
                                                Vec3d forward,
                                                Vec3d right,
                                                Vec3d up,
                                                ParryKind kind,
                                                float parriedDamage,
                                                long seed) {
        if (!isFinite(origin)) {
            return;
        }

        // Normalize basis defensively (avoid NaNs)
        forward = safeNormalize(forward, new Vec3d(0, 0, 1));
        right = safeNormalize(right, new Vec3d(1, 0, 0));
        up = safeNormalize(up, new Vec3d(0, 1, 0));

        // Spell Engine template particle ids (client-side spawn)
        var floatId = Identifier.of("spell_engine", "magic_spark_float");
        var ascendId = Identifier.of("spell_engine", "magic_spark_ascend");

        float level = clamp01(parriedDamage / 18.0f);

        // 20% bigger than the thinner-particles baseline
        float scale = 1.20f;

        Color blue = switch (kind) {
            case MAGIC -> new Color(0.25f, 0.55f, 1.00f);
            case RANGED -> new Color(0.10f, 0.65f, 1.00f);
            default -> new Color(0.15f, 0.60f, 1.00f);
        };
        Color white = Color.WHITE;

        ParticleEffect lineParticle = makeTemplateParticle(floatId, ParticleTypes.ELECTRIC_SPARK, blue, scale);
        ParticleEffect whiteFloatParticle = makeTemplateParticle(floatId, ParticleTypes.CRIT, white, scale);
        ParticleEffect whiteAscendParticle = makeTemplateParticle(ascendId, ParticleTypes.END_ROD, white, scale);

        // Tiny flash, client-side (no packet)
        world.addParticle(ParticleTypes.FLASH, true, origin.x, origin.y, origin.z, 0, 0, 0);

        var rand = new java.util.Random(seed);
        double length = 1.45 + level * 0.55;
        int steps = 14 + (int) Math.floor(level * 6);

        // 3 lines total
        int baseI = rand.nextInt(64);
        int[] rays = new int[]{baseI, baseI + 21, baseI + 42};

        for (int idx = 0; idx < rays.length; idx++) {
            int i = rays[idx];

            double ax = Math.cos(i * 2.4);
            double ay = Math.sin(i * 3.7);
            double az = Math.cos(i * 1.1);

            double mag = Math.sqrt(ax * ax + ay * ay + az * az);
            if (mag < 1e-6) continue;
            ax /= mag;
            ay /= mag;
            az /= mag;

            double wobble = 0.015 + level * 0.02;
            ax += (rand.nextDouble() - 0.5) * wobble;
            ay += (rand.nextDouble() - 0.5) * wobble;
            az += (rand.nextDouble() - 0.5) * wobble;

            // blue line (thin)
            for (int s = 0; s <= steps; s++) {
                double u = (double) s / (double) steps;
                double x = u * length * ax;
                double y = u * length * ay;
                double z = u * length * az;

                Vec3d p = origin
                        .add(right.multiply(x))
                        .add(up.multiply(y))
                        .add(forward.multiply(z));
                if (!isFinite(p)) continue;

                world.addParticle(lineParticle, true, p.x, p.y, p.z, 0, 0, 0);
            }

            // Sparse white sparks near the OUTER edge only
            for (int j = 0; j < 2; j++) {
                double u = 0.82 + rand.nextDouble() * 0.18;
                double x = u * length * ax;
                double y = u * length * ay;
                double z = u * length * az;

                Vec3d p = origin
                        .add(right.multiply(x))
                        .add(up.multiply(y))
                        .add(forward.multiply(z));
                if (!isFinite(p)) continue;

                world.addParticle(whiteFloatParticle, true, p.x, p.y, p.z, 0, 0, 0);

                Vec3d dirWorld = right.multiply(ax).add(up.multiply(ay)).add(forward.multiply(az));
                dirWorld = safeNormalize(dirWorld, forward);

                double vel = (0.16 + 0.10 * level);
                world.addParticle(whiteAscendParticle, true,
                        p.x, p.y, p.z,
                        dirWorld.x * vel,
                        dirWorld.y * vel,
                        dirWorld.z * vel);
            }
        }

        // Minimal core pop
        int pops = 3 + (int) Math.floor(level * 3);
        for (int k = 0; k < pops; k++) {
            double jx = (rand.nextDouble() - 0.5) * 0.10;
            double jy = (rand.nextDouble() - 0.5) * 0.10;
            double jz = (rand.nextDouble() - 0.5) * 0.10;
            world.addParticle(whiteFloatParticle, true, origin.x, origin.y, origin.z, jx, jy, jz);
            world.addParticle(lineParticle, true, origin.x, origin.y, origin.z, jx * 1.2, jy * 1.2, jz * 1.2);
        }
    }

    private static ParticleEffect makeTemplateParticle(Identifier id,
                                                       ParticleEffect fallback,
                                                       Color color,
                                                       float scale) {
        try {
            var effect = (ParticleEffect) Registries.PARTICLE_TYPE.get(id);
            if (effect instanceof TemplateParticleEffect template) {
                var copy = template.copy();
                var app = copy.createOrDefaultAppearance();
                app.color = color;
                app.scale = app.scale * scale;
                return (ParticleEffect) copy;
            }
            return effect != null ? effect : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static Vec3d safeNormalize(Vec3d v, Vec3d fallback) {
        if (!isFinite(v) || v.lengthSquared() < 1.0E-10) {
            return fallback;
        }
        var n = v.normalize();
        return isFinite(n) ? n : fallback;
    }

    private static boolean isFinite(Vec3d v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }
}
