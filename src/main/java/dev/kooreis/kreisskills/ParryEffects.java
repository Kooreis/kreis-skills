package dev.kooreis.kreisskills;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.particle.ParticleType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.spell_engine.internals.casting.SpellCast;
import net.spell_engine.utils.AnimationHelper;
import org.joml.Vector3f;

import java.util.List;

public final class ParryEffects {
    private ParryEffects() {}

    private static final List<Identifier> PARRY_ANIMATIONS = List.of(
            Identifier.of(KreisSkillsMod.MOD_ID, "two_handed_slash_vertical_right"),
            Identifier.of(KreisSkillsMod.MOD_ID, "two_handed_slash_vertical_left"),
            Identifier.of(KreisSkillsMod.MOD_ID, "two_handed_stab_right"),
            Identifier.of(KreisSkillsMod.MOD_ID, "two_handed_stab_left")
    );

    public static void onParrySuccess(ServerPlayerEntity player, ParryKind kind, int handSide, float parriedDamage) {
        if (!(player.getWorld() instanceof ServerWorld world)) {
            return;
        }

        // Knock the player back ~0.5 blocks (visual recoil)
        var forward = player.getRotationVec(1.0f).normalize();
        // Robust basis (avoid NaNs when looking straight up/down)
        var right = new Vec3d(-forward.z, 0.0, forward.x);
        if (right.lengthSquared() < 1.0E-6) {
            right = new Vec3d(1.0, 0.0, 0.0);
        } else {
            right = right.normalize();
        }
        var up = right.crossProduct(forward);
        if (up.lengthSquared() < 1.0E-6) {
            up = new Vec3d(0.0, 1.0, 0.0);
        } else {
            up = up.normalize();
        }

        // takeKnockback subtracts (x,z) internally -> supplying forward pushes backwards
        player.takeKnockback(0.45, forward.x, forward.z);

        // 1) Random parry animation (broadcast to tracking players via Spell Engine's animation packet)
        var chosen = PARRY_ANIMATIONS.get(player.getRandom().nextInt(PARRY_ANIMATIONS.size()));
        AnimationHelper.sendAnimation(
                player,
                PlayerLookup.tracking(player),
                SpellCast.Animation.MISC,
                chosen.toString(),
                1.2f
        );

        // 2) Particle burst at weapon tip area (~0.48 blocks forward from eye, slight hand offset)
        var origin = player.getEyePos()
                .add(forward.multiply(0.48))
                .add(right.multiply(0.18 * handSide))
                .add(up.multiply(-0.22));

        if (!isFinite(origin)) {
            // If math blows up (shouldn't after basis fixes), fall back to eye position.
            origin = player.getEyePos();
        }

        // IMPORTANT: Spell Engine's template particles are best spawned client-side.
        // Spawning them server-side can cause particle packet encode failures depending on
        // environment/modpack. We broadcast a compact payload and let clients render the burst.
        KreisSkillsNetwork.broadcastParryParticles(player,
                origin,
                forward,
                right,
                up,
                kind,
                parriedDamage,
                player.getRandom().nextLong()
        );

        // 3) Parry sound (custom), with slight pitch randomization.
        // "Reverb" is approximated by scheduling a few delayed echoes. Echo count/length scales with parried damage.
        var rand = player.getRandom();
        var sound = (kind == ParryKind.MELEE)
                ? KreisSkillsSounds.PARRY_V_ONE
                : KreisSkillsSounds.PARRY_V_TWO;

        float baseVolume = 0.95f;
        float basePitch = 0.96f + (rand.nextFloat() - 0.5f) * 0.12f; // +/- ~0.06

        world.playSound(null,
                origin.x,
                origin.y,
                origin.z,
                sound,
                SoundCategory.PLAYERS,
                baseVolume,
                basePitch
        );

        scheduleReverbEchoes(world, origin, sound, baseVolume, basePitch, parriedDamage, rand.nextLong());

        // 4) Mild camera shake + faint zoom-out (client-only, via Perception when present)
        KreisSkillsNetwork.sendParryShake(player,
                0.30f,   // rotation amplitude
                0.05f,   // offset amplitude
                0.10f,   // fov amplitude (positive = zoom-out)
                8.5f,    // speed
                8,       // duration ticks
                0,       // fade-in ticks
                6        // fade-out ticks
        );
    }

    private static void scheduleReverbEchoes(ServerWorld world,
                                             Vec3d origin,
                                             net.minecraft.sound.SoundEvent sound,
                                             float baseVolume,
                                             float basePitch,
                                             float parriedDamage,
                                             long seed) {
        // Minecraft doesn't expose a proper DSP "reverb" filter; we approximate a reverb tail
        // by scheduling a few quiet, slightly detuned repeats (echoes). Damage increases:
        // - number of echoes
        // - tail length
        // - early reflection density
        float level = clamp01((parriedDamage - 1.5f) / 16.0f);
        int echoes = 2 + (int) Math.floor(level * 6.0f);       // 2..8
        int delayBase = 1 + (int) Math.floor(level * 3.0f);    // 1..4 ticks between early reflections

        var rand = new java.util.Random(seed);
        long now = world.getServer().getOverworld().getTime();

        for (int i = 0; i < echoes; i++) {
            // Make a denser early tail, then space out.
            int delay = (i < 3)
                    ? delayBase * (i + 1)
                    : (delayBase * 3) + (i - 2) * (2 + (int) Math.floor(level * 3.0f));

            float decay = (float) Math.pow(0.58, i + 1);
            float vol = baseVolume * decay * (0.55f + 0.65f * level);
            float pitch = (basePitch * (1.0f - 0.018f * (i + 1)))
                    + (float) ((rand.nextDouble() - 0.5) * 0.08);

            // Small position jitter helps sell the "room" effect.
            Vec3d jitter = new Vec3d(
                    (rand.nextDouble() - 0.5) * 0.35,
                    (rand.nextDouble() - 0.5) * 0.20,
                    (rand.nextDouble() - 0.5) * 0.35
            );

            KreisSkillsScheduler.scheduleSound(world,
                    now + delay,
                    origin.add(jitter),
                    sound,
                    SoundCategory.PLAYERS,
                    vol,
                    pitch
            );
        }
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static boolean isFinite(Vec3d v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    private static void spawnParryParticles(ServerWorld world,
                                       Vec3d origin,
                                       Vec3d forward,
                                       Vec3d right,
                                       Vec3d up,
                                       ParryKind kind,
                                       float parriedDamage,
                                       long seed) {
    // Deterministic "math" rays (thin, low-occlusion): 3 primary lines + sparse outer-edge sparkles.
    // Equations (i is an integer ray index; u is progress 0..1):
    //   x = u * cos(i * 2.4)
    //   y = u * sin(i * 3.7)
    //   z = u * cos(i * 1.1)

    var rand = new java.util.Random(seed);

    // Spell Engine particle ids requested:
    // - Line + dust-like particles: spell_engine:magic_spark_float
    // - Accent / "end rod"-like particles: spell_engine:magic_spark_ascend
    var floatId = Identifier.of("spell_engine", "magic_spark_float");
    var ascendId = Identifier.of("spell_engine", "magic_spark_ascend");

    // Color the FLOAT particles: blue for lines, white for a few edge sparkles.
    Vector3f blue = switch (kind) {
        case MAGIC -> new Vector3f(0.25f, 0.55f, 1.00f);
        case RANGED -> new Vector3f(0.10f, 0.65f, 1.00f);
        default -> new Vector3f(0.15f, 0.60f, 1.00f);
    };

    // 20% bigger than previous iteration (best-effort via TemplateParticleEffect scale when supported).
    float scale = 1.20f;

    ParticleEffect lineParticle = resolveScaledParticle(floatId, ParticleTypes.ELECTRIC_SPARK, scale, blue.x, blue.y, blue.z, 1.0f);
    ParticleEffect whiteFloatParticle = resolveScaledParticle(floatId, ParticleTypes.CRIT, scale, 1.0f, 1.0f, 1.0f, 1.0f);
    ParticleEffect whiteAscendParticle = resolveScaledParticle(ascendId, ParticleTypes.END_ROD, scale, 1.0f, 1.0f, 1.0f, 1.0f);

    // Tiny flash only (avoid screen fill)
    world.spawnParticles(ParticleTypes.FLASH, origin.x, origin.y, origin.z, 1, 0, 0, 0, 0);

    float level = clamp01(parriedDamage / 18.0f);
    double length = 1.45 + level * 0.55;
    int steps = 14 + (int) Math.floor(level * 6); // 14..20 points per line

    // 3 lines total
    int baseI = rand.nextInt(64);
    int[] rays = new int[] { baseI, baseI + 21, baseI + 42 };

    for (int idx = 0; idx < rays.length; idx++) {
        int i = rays[idx];

        double ax = Math.cos(i * 2.4);
        double ay = Math.sin(i * 3.7);
        double az = Math.cos(i * 1.1);

        double mag = Math.sqrt(ax * ax + ay * ay + az * az);
        if (mag < 1e-6) continue;
        ax /= mag; ay /= mag; az /= mag;

        // subtle wobble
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

            if (!isFinite(p)) {
                continue;
            }

            world.spawnParticles(lineParticle, p.x, p.y, p.z, 1, 0.0015, 0.0015, 0.0015, 0.0);
        }

        // Sparse white sparks near the OUTER edge only
        for (int j = 0; j < 2; j++) {
            double u = 0.82 + rand.nextDouble() * 0.18; // outer 18%
            double x = u * length * ax;
            double y = u * length * ay;
            double z = u * length * az;

            Vec3d p = origin
                    .add(right.multiply(x))
                    .add(up.multiply(y))
                    .add(forward.multiply(z));

            if (!isFinite(p)) {
                continue;
            }

            world.spawnParticles(whiteFloatParticle, p.x, p.y, p.z, 1, 0.002, 0.002, 0.002, 0.0);

            // a couple of star-like particles at the outer edge
            Vec3d dirWorld = right.multiply(ax).add(up.multiply(ay)).add(forward.multiply(az));
            if (!isFinite(dirWorld) || dirWorld.lengthSquared() < 1.0E-8) {
                dirWorld = forward;
            } else {
                dirWorld = dirWorld.normalize();
            }
            world.spawnParticles(
                    whiteAscendParticle,
                    p.x,
                    p.y,
                    p.z,
                    1,
                    dirWorld.x * (0.16 + 0.10 * level),
                    dirWorld.y * (0.16 + 0.10 * level),
                    dirWorld.z * (0.16 + 0.10 * level),
                    0.02
            );
        }
    }

    // Minimal core pop (converted to Spell Engine particles, reduced)
    int pops = 3 + (int) Math.floor(level * 3);
    world.spawnParticles(whiteFloatParticle, origin.x, origin.y, origin.z, pops, 0.05, 0.05, 0.05, 0.10);
    world.spawnParticles(lineParticle, origin.x, origin.y, origin.z, pops + 2, 0.06, 0.06, 0.06, 0.12);
}

    /**
     * Looks up a particle id and (best-effort) applies appearance scale + color when the underlying
     * ParticleEffect supports Spell Engine's TemplateParticleEffect API.
     *
     * This uses reflection to avoid hard-linking to client-only Spell Engine classes on dedicated servers.
     */
    private static ParticleEffect resolveScaledParticle(Identifier particleId,
                                                       ParticleEffect fallback,
                                                       float scale,
                                                       float r, float g, float b, float a) {
        ParticleType<?> type;
        try {
            type = Registries.PARTICLE_TYPE.get(particleId);
        } catch (Throwable t) {
            return fallback;
        }
        if (!(type instanceof ParticleEffect effect)) {
            return fallback;
        }

        // If it has a copy() method, prefer copy so we don't mutate shared registry objects.
        Object working = effect;
        try {
            var copyMethod = effect.getClass().getMethod("copy");
            working = copyMethod.invoke(effect);
        } catch (Throwable ignored) {
            // no copy() -> use as-is
        }

        // Try to set appearance.scale and appearance.color (Spell Engine TemplateParticleEffect).
        try {
            Object appearance;
            try {
                appearance = working.getClass().getMethod("createOrDefaultAppearance").invoke(working);
            } catch (Throwable ignored) {
                appearance = working.getClass().getMethod("getAppearance").invoke(working);
            }

            if (appearance != null) {
                // scale
                try {
                    var scaleField = appearance.getClass().getField("scale");
                    float base = scaleField.getFloat(appearance);
                    scaleField.setFloat(appearance, base * scale);
                } catch (Throwable ignored) { }

                // color
                try {
                    var colorField = appearance.getClass().getField("color");
                    Class<?> colorClass = Class.forName("net.spell_engine.client.util.Color");
                    Object colorObj;
                    try {
                        colorObj = colorClass.getConstructor(float.class, float.class, float.class, float.class).newInstance(r, g, b, a);
                    } catch (Throwable ignored) {
                        colorObj = colorClass.getConstructor(float.class, float.class, float.class).newInstance(r, g, b);
                    }
                    colorField.set(appearance, colorObj);
                } catch (Throwable ignored) { }

                try {
                    // push it back, in case the impl expects it
                    var setAppearance = working.getClass().getMethod("setAppearance", appearance.getClass());
                    setAppearance.invoke(working, appearance);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) {
            // not a TemplateParticleEffect
        }

        return (working instanceof ParticleEffect pe) ? pe : fallback;
    }
}
