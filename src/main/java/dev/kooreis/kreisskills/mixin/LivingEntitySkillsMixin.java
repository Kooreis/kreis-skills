package dev.kooreis.kreisskills.mixin;

import dev.kooreis.kreisskills.ParryDamageTypes;
import dev.kooreis.kreisskills.ParryEffects;
import dev.kooreis.kreisskills.ParryKind;
import dev.kooreis.kreisskills.ParryState;
import dev.kooreis.kreisskills.SkillsState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.spell_engine.internals.casting.SpellCasterEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntitySkillsMixin {

    /**
     * Cancel damage for:
     * - Shield bash i-frames
     * - Active parry window (spell-specific kind)
     * - Magic barrier stacks (magic + ranged only)
     */
    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void kreisSkills$damageCancel(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        var self = (LivingEntity) (Object) this;

        if (self.getWorld().isClient()) {
            return;
        }
        if (!(self instanceof ServerPlayerEntity player)) {
            return;
        }
        if (amount <= 0.0f) {
            return;
        }

        long now = player.getWorld().getTime();

        // 0) Shield bash i-frames
        if (SkillsState.isBashing(player, now)) {
            cir.setReturnValue(false);
            cir.cancel();
            return;
        }

        // Classify incoming damage (used by parry + barrier)
        ParryKind kind = ParryDamageTypes.kindFor(source);

        // 1) Parry window (takes priority over barrier so barrier stacks aren't wasted)
        if (kind != null) {
            var window = ParryState.peekIfActive(player, now);
            if (window != null && window.profile().allows(kind)) {
                window = ParryState.consumeIfActive(player, now);
                if (window != null) {
                    // Successful parry should reset the cooldown.
                    try {
                        ((SpellCasterEntity) player).getCooldownManager().remove(window.spellId());
                    } catch (Throwable ignored) { }

                    // Knock attacker away on successful parry (~0.75 blocks).
                    try {
                        var attackerEntity = source.getAttacker();
                        if (attackerEntity instanceof LivingEntity attacker) {
                            double dx = player.getX() - attacker.getX();
                            double dz = player.getZ() - attacker.getZ();
                            attacker.takeKnockback(0.75, dx, dz);
                        }
                    } catch (Throwable ignored) { }

                    ParryEffects.onParrySuccess(player, kind, window.handSide(), amount);
                    cir.setReturnValue(false);
                    cir.cancel();
                    return;
                }
            }
        }

        // 2) Magic barrier stacks (magic + ranged only)
        if (kind == ParryKind.MAGIC || kind == ParryKind.RANGED) {
            if (SkillsState.getBarrierStacks(player) > 0) {
                SkillsState.consumeBarrierStack(player, kind, amount);

                // If a projectile entity exists, discard it so it doesn't continue.
                try {
                    Entity src = source.getSource();
                    if (src instanceof ProjectileEntity projectile) {
                        projectile.discard();
                    }
                } catch (Throwable ignored) { }

                cir.setReturnValue(false);
                cir.cancel();
            }
        }
    }

    /**
     * Damage scaling for Adversio stance:
     * - Incoming damage taken by an Adversio player: +60%
     * - Outgoing MELEE damage dealt by an Adversio player: +30%
     */
    @ModifyVariable(method = "damage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float kreisSkills$modifyDamageAmount(DamageSource source, float amount) {
        var self = (LivingEntity) (Object) this;

        if (self.getWorld().isClient()) {
            return amount;
        }
        if (amount <= 0.0f) {
            return amount;
        }

        // Incoming multiplier
        if (self instanceof ServerPlayerEntity victimPlayer) {
            if (SkillsState.isAdversioEnabled(victimPlayer)) {
                amount *= 1.60f;
            }
        }

        // Outgoing melee multiplier
        try {
            var attacker = source.getAttacker();
            if (attacker instanceof ServerPlayerEntity attackerPlayer) {
                if (SkillsState.isAdversioEnabled(attackerPlayer)) {
                    ParryKind kind = ParryDamageTypes.kindFor(source);
                    if (kind == ParryKind.MELEE) {
                        amount *= 1.30f;
                    }
                }
            }
        } catch (Throwable ignored) { }

        return amount;
    }
}
