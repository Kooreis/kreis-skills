package dev.kooreis.kreisparry;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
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

        // 0.5 seconds @ 20 TPS
        ParryState.start(serverPlayer, world.getTime(), 10);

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
}
