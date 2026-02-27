package dev.kooreis.kreisskills;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.spell_engine.client.particle.TemplateParticleEffect;
import net.spell_engine.client.util.Color;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class KreisSkillsClient implements ClientModInitializer {

    private static final Map<Integer, BarrierClientState> BARRIERS = new HashMap<>();

    @Override
    public void onInitializeClient() {
        KreisSkillsNetwork.init();

        ClientPlayNetworking.registerGlobalReceiver(KreisSkillsNetwork.ParryShakePayload.PACKET_ID, (packet, context) -> {
            context.client().execute(() -> {
                if (!FabricLoader.getInstance().isModLoaded("perception")) {
                    return;
                }

                var client = MinecraftClient.getInstance();
                var player = client.player;
                if (player == null) {
                    return;
                }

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

        ClientPlayNetworking.registerGlobalReceiver(KreisSkillsNetwork.ParryParticlesPayload.PACKET_ID, (packet, context) -> {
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

        ClientPlayNetworking.registerGlobalReceiver(KreisSkillsNetwork.BarrierStatePayload.PACKET_ID, (packet, context) -> {
            context.client().execute(() -> {
                var client = MinecraftClient.getInstance();
                ClientWorld world = client.world;
                if (world == null) {
                    return;
                }

                long now = world.getTime();
                var state = BARRIERS.computeIfAbsent(packet.entityId(), id -> new BarrierClientState());
                state.stacks = Math.max(0, packet.stacks());
                state.lastUpdateTick = now;

                // Burst on cast/consume
                KreisSkillsNetwork.BarrierEvent event;
                try {
                    event = KreisSkillsNetwork.BarrierEvent.values()[Math.max(0, Math.min(KreisSkillsNetwork.BarrierEvent.values().length - 1, packet.eventOrdinal()))];
                } catch (Throwable t) {
                    event = KreisSkillsNetwork.BarrierEvent.SYNC;
                }

                Entity entity = world.getEntityById(packet.entityId());
                if (entity != null && (event == KreisSkillsNetwork.BarrierEvent.CAST || event == KreisSkillsNetwork.BarrierEvent.CONSUME)) {
                    spawnBarrierBurst(world, entity, state.stacks, event);
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(KreisSkillsNetwork.SkillBurstPayload.PACKET_ID, (packet, context) -> {
            context.client().execute(() -> {
                var client = MinecraftClient.getInstance();
                ClientWorld world = client.world;
                if (world == null) {
                    return;
                }
                Entity entity = world.getEntityById(packet.entityId());
                if (entity == null) {
                    return;
                }

                KreisSkillsNetwork.BurstKind kind;
                try {
                    kind = KreisSkillsNetwork.BurstKind.values()[Math.max(0, Math.min(KreisSkillsNetwork.BurstKind.values().length - 1, packet.burstOrdinal()))];
                } catch (Throwable t) {
                    kind = KreisSkillsNetwork.BurstKind.BUFF;
                }

                spawnSkillBurst(world, entity, kind);
            });
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ClientWorld world = client.world;
            if (world == null) {
                return;
            }
            long now = world.getTime();

            // prune + loop particles
            Iterator<Map.Entry<Integer, BarrierClientState>> it = BARRIERS.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                var state = entry.getValue();
                if (state.stacks <= 0) {
                    if (now - state.lastUpdateTick > 20) {
                        it.remove();
                    }
                    continue;
                }
                if (now - state.lastUpdateTick > 100) {
                    // stale (player moved out of range etc.)
                    it.remove();
                    continue;
                }

                Entity entity = world.getEntityById(entry.getKey());
                if (entity == null) {
                    continue;
                }

                spawnBarrierLoop(world, entity, state.stacks, now);
            }
        });
    }

    // region Barrier visuals

    private static void spawnBarrierLoop(ClientWorld world, Entity entity, int stacks, long tick) {
        // Very light "ring" so it doesn't obscure the screen.
        var floatId = Identifier.of("spell_engine", "magic_spark_float");
        ParticleEffect ringParticle = makeTemplateParticle(floatId, ParticleTypes.ELECTRIC_SPARK, new Color(0.20f, 0.60f, 1.00f), 0.85f);

        double radius = 0.85 + stacks * 0.15;
        double ang = (tick * 0.40) + (entity.getId() * 1.7);
        double x = entity.getX() + Math.cos(ang) * radius;
        double z = entity.getZ() + Math.sin(ang) * radius;
        double y = entity.getBodyY(0.62);

        world.addParticle(ringParticle, true, x, y, z, 0, 0.004, 0);

        // secondary point opposite side every other tick
        if ((tick & 1) == 0) {
            double x2 = entity.getX() - Math.cos(ang) * radius;
            double z2 = entity.getZ() - Math.sin(ang) * radius;
            world.addParticle(ringParticle, true, x2, y, z2, 0, 0.004, 0);
        }
    }

    private static void spawnBarrierBurst(ClientWorld world, Entity entity, int stacks, KreisSkillsNetwork.BarrierEvent event) {
        var floatId = Identifier.of("spell_engine", "magic_spark_float");
        var ascendId = Identifier.of("spell_engine", "magic_spark_ascend");

        Color blue = new Color(0.20f, 0.60f, 1.00f);
        Color white = Color.WHITE;

        float scale = 1.05f;
        ParticleEffect ringParticle = makeTemplateParticle(floatId, ParticleTypes.ELECTRIC_SPARK, blue, scale);
        ParticleEffect sparkle = makeTemplateParticle(ascendId, ParticleTypes.END_ROD, white, scale);

        double radius = 0.9 + Math.max(0, stacks) * 0.16;
        int points = (event == KreisSkillsNetwork.BarrierEvent.CAST) ? 18 : 10;

        double y = entity.getBodyY(0.62);
        for (int i = 0; i < points; i++) {
            double ang = (i / (double) points) * Math.PI * 2.0;
            double x = entity.getX() + Math.cos(ang) * radius;
            double z = entity.getZ() + Math.sin(ang) * radius;
            world.addParticle(ringParticle, true, x, y, z, 0, 0.010, 0);
        }
        for (int i = 0; i < 6; i++) {
            double rx = (world.random.nextDouble() - 0.5) * 0.25;
            double rz = (world.random.nextDouble() - 0.5) * 0.25;
            world.addParticle(sparkle, true, entity.getX(), y, entity.getZ(), rx, 0.06, rz);
        }
    }

    private static void spawnSkillBurst(ClientWorld world, Entity entity, KreisSkillsNetwork.BurstKind kind) {
        var floatId = Identifier.of("spell_engine", "magic_spark_float");
        var ascendId = Identifier.of("spell_engine", "magic_spark_ascend");

        Color c = switch (kind) {
            case BASH -> new Color(0.85f, 0.85f, 0.95f);
            case SLASH -> new Color(0.25f, 0.70f, 1.00f);
            case ADVERSIO_ON -> new Color(0.95f, 0.25f, 0.25f);
            case ADVERSIO_OFF -> new Color(0.60f, 0.70f, 0.85f);
            default -> new Color(0.35f, 0.65f, 1.00f);
        };

        ParticleEffect p = makeTemplateParticle(floatId, ParticleTypes.ELECTRIC_SPARK, c, 1.05f);
        ParticleEffect sparkle = makeTemplateParticle(ascendId, ParticleTypes.END_ROD, Color.WHITE, 1.05f);

        double y = entity.getBodyY(0.65);
        for (int i = 0; i < 10; i++) {
            double vx = (world.random.nextDouble() - 0.5) * 0.25;
            double vy = world.random.nextDouble() * 0.06;
            double vz = (world.random.nextDouble() - 0.5) * 0.25;
            world.addParticle(p, true, entity.getX(), y, entity.getZ(), vx, vy, vz);
        }
        for (int i = 0; i < 4; i++) {
            double vx = (world.random.nextDouble() - 0.5) * 0.20;
            double vy = 0.08 + world.random.nextDouble() * 0.05;
            double vz = (world.random.nextDouble() - 0.5) * 0.20;
            world.addParticle(sparkle, true, entity.getX(), y, entity.getZ(), vx, vy, vz);
        }
    }

    private static final class BarrierClientState {
        int stacks = 0;
        long lastUpdateTick = 0;
    }

    // endregion

    // region Parry particle burst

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

        forward = safeNormalize(forward, new Vec3d(0, 0, 1));
        right = safeNormalize(right, new Vec3d(1, 0, 0));
        up = safeNormalize(up, new Vec3d(0, 1, 0));

        var floatId = Identifier.of("spell_engine", "magic_spark_float");
        var ascendId = Identifier.of("spell_engine", "magic_spark_ascend");

        float level = clamp01(parriedDamage / 18.0f);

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

        world.addParticle(ParticleTypes.FLASH, true, origin.x, origin.y, origin.z, 0, 0, 0);

        var rand = new java.util.Random(seed);
        double length = 1.45 + level * 0.55;
        int steps = 14 + (int) Math.floor(level * 6);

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

    // endregion
}
