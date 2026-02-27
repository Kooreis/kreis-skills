package dev.kooreis.kreisskills;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.spell_engine.api.spell.container.SpellContainerHelper;
import net.spell_engine.api.spell.Spell;
import net.spell_engine.internals.SpellHelper;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public final class ParrySpellDelivery {
    private ParrySpellDelivery() {}

    public static boolean onDelivery(World world,
                                    RegistryEntry<Spell> spellEntry,
                                    PlayerEntity caster,
                                    List<SpellHelper.DeliveryTarget> targets,
                                    SpellHelper.ImpactContext context,
                                    @Nullable Vec3d targetLocation) {
        if (world.isClient()) {
            return true;
        }
        if (!(caster instanceof ServerPlayerEntity serverPlayer)) {
            return true;
        }

        // Identify which hand holds the parry spell container (so we can offset particles sensibly).
        var spellId = spellEntry.getKey().map(key -> key.getValue()).orElse(Identifier.of(KreisSkillsMod.MOD_ID, "melee_parry"));
        int handSide = resolveHandSide(serverPlayer, spellId);

        ParryProfile profile = profileFor(spellId);

        // Open a 0.5s parry window (reject if one is already active).
        boolean started = ParryState.startIfReady(serverPlayer, world.getTime(), ParryState.WINDOW_TICKS, handSide, spellId, profile);
        if (!started) {
            return false;
        }

        // Subtle feedback to indicate the parry window is open.
        if (world instanceof ServerWorld serverWorld) {
            serverWorld.spawnParticles(
                    ParticleTypes.SWEEP_ATTACK,
                    serverPlayer.getX(),
                    serverPlayer.getBodyY(0.65),
                    serverPlayer.getZ(),
                    1,
                    0.0, 0.0, 0.0,
                    0.0
            );
        }

        return true;
    }

    private static ParryProfile profileFor(Identifier spellId) {
        // Use the id path so this still works even if someone aliases the namespace in dev.
        String path = spellId.getPath();
        return switch (path) {
            case "melee_parry" -> ParryProfile.MELEE_ONLY;
            case "magic_parry" -> ParryProfile.MAGIC_ONLY;
            case "ranged_parry" -> ParryProfile.RANGED_ONLY;
            case "parry_all" -> ParryProfile.ALL;
            default -> ParryProfile.ALL;
        };
    }

    private static int resolveHandSide(ServerPlayerEntity player, Identifier spellId) {
        try {
            var main = player.getMainHandStack();
            var mainContainer = SpellContainerHelper.containerFromItemStack(main);
            if (SpellContainerHelper.contains(mainContainer, spellId)) {
                return +1;
            }

            var off = player.getOffHandStack();
            var offContainer = SpellContainerHelper.containerFromItemStack(off);
            if (SpellContainerHelper.contains(offContainer, spellId)) {
                return -1;
            }
        } catch (Throwable ignored) {
            // Spell Engine not present / API changed.
        }
        return +1; // default to main hand
    }
}
