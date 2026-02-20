package dev.kooreis.kreisparry;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.spell_engine.internals.casting.SpellCast;
import net.spell_engine.utils.AnimationHelper;

import java.util.List;

public final class ParryEffects {
    private ParryEffects() {}

    private static final List<Identifier> PARRY_ANIMATIONS = List.of(
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_vertical_right"),
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_vertical_left"),
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_horizontal_right"),
            Identifier.of(KreisParryMod.MOD_ID, "two_handed_slash_horizontal_left")
    );

    public static void onParrySuccess(ServerPlayerEntity player) {
        if (!(player.getWorld() instanceof ServerWorld world)) {
            return;
        }

        // 1) Random parry animation (broadcast to tracking players via Spell Engine's animation packet)
        var chosen = PARRY_ANIMATIONS.get(player.getRandom().nextInt(PARRY_ANIMATIONS.size()));
        AnimationHelper.sendAnimation(
                player,
                PlayerLookup.tracking(player),
                SpellCast.Animation.MISC,
                chosen.toString(),
                1.2f
        );

        // 2) Spark particles
        world.spawnParticles(
                ParticleTypes.ELECTRIC_SPARK,
                player.getX(),
                player.getBodyY(0.75),
                player.getZ(),
                30,
                0.45, 0.55, 0.45,
                0.15
        );
        world.spawnParticles(
                ParticleTypes.CRIT,
                player.getX(),
                player.getBodyY(0.9),
                player.getZ(),
                12,
                0.35, 0.35, 0.35,
                0.2
        );

        // 3) Parry sound
        world.playSound(null,
                player.getBlockPos(),
                SoundEvents.ITEM_SHIELD_BLOCK,
                SoundCategory.PLAYERS,
                0.9f,
                1.25f
        );

        // 4) Mild camera shake + zoom (client-only, via Perception when present)
        KreisParryNetwork.sendParryShake(player,
                0.35f,   // rotation amplitude
                0.06f,   // offset amplitude
                -0.18f,  // fov amplitude (negative = zoom)
                8.0f,    // speed
                8,       // duration ticks
                0,       // fade-in ticks
                6        // fade-out ticks
        );
    }
}
