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
        // Damage -> reverb tail
        // 0 dmg => very subtle. High dmg => more echoes + longer spacing.
        float level = clamp01((parriedDamage - 2.0f) / 12.0f);
        int echoes = 1 + (int) Math.floor(level * 3.0f);      // 1..4
        int delayBase = 2 + (int) Math.floor(level * 5.0f);   // 2..7 ticks

        var rand = new java.util.Random(seed);
        long now = world.getServer().getOverworld().getTime();

        for (int i = 0; i < echoes; i++) {
            int delay = delayBase * (i + 1);
            float vol = baseVolume * (0.42f / (i + 1)) * (0.65f + 0.65f * level);
            float pitch = (basePitch * (1.0f - 0.025f * (i + 1))) + (float) ((rand.nextDouble() - 0.5) * 0.06);

            KreisParryScheduler.scheduleSound(
                    world,
                    now + delay,
                    origin,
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
        // "Blue lines" + white sparkles, approximating the reference image.
        // We draw several short dust rays (static positions), plus moving white end-rod particles.

        var rand = new java.util.Random(seed);

        // Slightly different tint per parry kind (still predominantly blue)
        Vector3f color = switch (kind) {
            case MAGIC -> new Vector3f(0.25f, 0.55f, 1.00f);
            case RANGED -> new Vector3f(0.10f, 0.65f, 1.00f);
            default -> new Vector3f(0.15f, 0.60f, 1.00f);
        };
        var dust = new DustParticleEffect(color, 1.2f);

        world.spawnParticles(ParticleTypes.FLASH, origin.x, origin.y, origin.z, 1, 0, 0, 0, 0);

        // Flourish a bit more, and scale slightly with damage.
        float dmgBoost = 0.85f + clamp01(parriedDamage / 16.0f) * 0.65f;
        int rays = (int) Math.floor(12 * dmgBoost);
        double rayLen = 1.55 * dmgBoost;
        int steps = (int) Math.floor(14 * dmgBoost);

        for (int i = 0; i < rays; i++) {
            // Cone around forward with some random spread
            double spreadRight = (rand.nextDouble() - 0.5) * 0.9;
            double spreadUp = (rand.nextDouble() - 0.5) * 0.7;
            var dir = forward
                    .add(right.multiply(spreadRight))
                    .add(up.multiply(spreadUp))
                    .normalize();

            for (int s = 0; s <= steps; s++) {
                double t = (rayLen / steps) * s;
                var p = origin.add(dir.multiply(t));
                // Slightly thicker lines
                world.spawnParticles(dust, p.x, p.y, p.z, 2, 0.005, 0.005, 0.005, 0.0);
            }

            // White sparkles that travel outward
            world.spawnParticles(
                    ParticleTypes.END_ROD,
                    origin.x,
                    origin.y,
                    origin.z,
                    3,
                    dir.x * 0.45,
                    dir.y * 0.45,
                    dir.z * 0.45,
                    0.05
            );
        }

        // Extra white pop
        world.spawnParticles(ParticleTypes.CRIT, origin.x, origin.y, origin.z, (int) (14 * dmgBoost), 0.10, 0.10, 0.10, 0.28);
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK, origin.x, origin.y, origin.z, (int) (28 * dmgBoost), 0.12, 0.12, 0.12, 0.30);

        // A few fast sparks to emphasize "stream" feel
        world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,
                origin.x, origin.y, origin.z,
                (int) (10 * dmgBoost),
                forward.x * 0.65, forward.y * 0.15, forward.z * 0.65,
                0.10);
    }
}
