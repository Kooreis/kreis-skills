package dev.kooreis.kreisparry;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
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
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_vertical_right"),
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_vertical_left"),
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_horizontal_right"),
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_horizontal_left")
    );

    public static void onParrySuccess(ServerPlayerEntity player, ParryKind kind, int handSide, float parriedDamage) {
        if (!(player.getWorld() instanceof ServerWorld world)) {
            return;
        }

        // Knock the player back ~0.5 blocks (visual recoil)
        var forward = player.getRotationVec(1.0f).normalize();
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
        var up = new Vec3d(0, 1, 0);
        var right = forward.crossProduct(up).normalize();
        var origin = player.getEyePos()
                .add(forward.multiply(0.48))
                .add(right.multiply(0.18 * handSide))
                .add(up.multiply(-0.22));

        spawnParryParticles(world, origin, forward, right, up, kind, parriedDamage, player.getRandom().nextLong());

        // 3) Parry sound (custom), with slight pitch randomization.
        // "Reverb" is approximated by scheduling a few delayed echoes. Echo count/length scales with parried damage.
        var rand = player.getRandom();
        var sound = (kind == ParryKind.MELEE)
                ? KreisParrySounds.PARRY_V_ONE
                : KreisParrySounds.PARRY_V_TWO;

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
        KreisParryNetwork.sendParryShake(player,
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

            KreisParryScheduler.scheduleSound(world,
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

    private static void spawnParryParticles(ServerWorld world,
                                           Vec3d origin,
                                           Vec3d forward,
                                           Vec3d right,
                                           Vec3d up,
                                           ParryKind kind,
                                           float parriedDamage,
                                           long seed) {
        // Switch to a deterministic "math" burst to get crisp line streams like the reference.
        // Equations (t is our parameter):
        //   x = (t - floor(t)) * cos(floor(t) * 2.4)
        //   y = (t - floor(t)) * sin(floor(t) * 3.7)
        //   z = (t - floor(t)) * cos(floor(t) * 1.1)
        // Interpreting: each integer i = floor(t) defines a ray direction; frac(t) is progress along the ray.

        var rand = new java.util.Random(seed);

        // Slightly different tint per parry kind (still predominantly blue)
        Vector3f blue = switch (kind) {
            case MAGIC -> new Vector3f(0.25f, 0.55f, 1.00f);
            case RANGED -> new Vector3f(0.10f, 0.65f, 1.00f);
            default -> new Vector3f(0.15f, 0.60f, 1.00f);
        };
        var blueDust = new DustParticleEffect(blue, 1.25f);
        var whiteDust = new DustParticleEffect(new Vector3f(1.0f, 1.0f, 1.0f), 1.0f);

        world.spawnParticles(ParticleTypes.FLASH, origin.x, origin.y, origin.z, 1, 0, 0, 0, 0);

        float level = clamp01(parriedDamage / 18.0f);
        double length = 1.9 + level * 1.4;           // flourish outward more with damage
        int rayCount = 42 + (int) Math.floor(level * 26); // 42..68 rays
        int steps = 16 + (int) Math.floor(level * 10);    // 16..26 points per ray

        // Blue line streams
        for (int i = 0; i < rayCount; i++) {
            double ax = Math.cos(i * 2.4);
            double ay = Math.sin(i * 3.7);
            double az = Math.cos(i * 1.1);

            // Normalize direction so all rays have similar length.
            double mag = Math.sqrt(ax * ax + ay * ay + az * az);
            if (mag < 1e-6) {
                continue;
            }
            ax /= mag;
            ay /= mag;
            az /= mag;

            // Slight random wobble keeps it from looking perfectly uniform.
            double wobble = 0.03 + level * 0.05;
            ax += (rand.nextDouble() - 0.5) * wobble;
            ay += (rand.nextDouble() - 0.5) * wobble;
            az += (rand.nextDouble() - 0.5) * wobble;

            for (int s = 0; s <= steps; s++) {
                double u = (double) s / (double) steps; // (t - floor(t))
                double x = u * length * ax;
                double y = u * length * ay;
                double z = u * length * az;

                // Local->world transform (x=right, y=up, z=forward)
                Vec3d p = origin
                        .add(right.multiply(x))
                        .add(up.multiply(y))
                        .add(forward.multiply(z));

                // Dense blue line
                world.spawnParticles(blueDust, p.x, p.y, p.z, 2, 0.003, 0.003, 0.003, 0.0);

                // White sparkle accents along the line
                if ((s % 4) == 0) {
                    world.spawnParticles(whiteDust, p.x, p.y, p.z, 1, 0.001, 0.001, 0.001, 0.0);
                }
            }

            Vec3d dirWorld = right.multiply(ax).add(up.multiply(ay)).add(forward.multiply(az));

            // White "star" particles that shoot outward from origin
            world.spawnParticles(
                    ParticleTypes.END_ROD,
                    origin.x,
                    origin.y,
                    origin.z,
                    2,
                    dirWorld.x * (0.55 + 0.35 * level),
                    dirWorld.y * (0.55 + 0.35 * level),
                    dirWorld.z * (0.55 + 0.35 * level),
                    0.03
            );
        }

        // Core spark pop
        int whitePops = 14 + (int) Math.floor(level * 14);
        int blueSparks = 22 + (int) Math.floor(level * 26);
        world.spawnParticles(ParticleTypes.CRIT, origin.x, origin.y, origin.z, whitePops, 0.10, 0.10, 0.10, 0.30);
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, origin.x, origin.y, origin.z, blueSparks, 0.12, 0.12, 0.12, 0.32);
    }
}
