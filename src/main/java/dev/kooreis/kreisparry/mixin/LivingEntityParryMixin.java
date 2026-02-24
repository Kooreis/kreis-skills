package dev.kooreis.kreisparry.mixin;

import dev.kooreis.kreisparry.ParryEffects;
import dev.kooreis.kreisparry.ParryDamageTypes;
import dev.kooreis.kreisparry.ParryKind;
import dev.kooreis.kreisparry.ParryState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.spell_engine.internals.casting.SpellCasterEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public class LivingEntityParryMixin {

    @Inject(method = "damage", at = @At("HEAD"), cancellable = true)
    private void kreisparry$damage(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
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

        // Only parry configured damage types.
        ParryKind kind = ParryDamageTypes.kindFor(source);
        if (kind == null) {
            return;
        }

        long now = player.getWorld().getTime();
        var window = ParryState.peekIfActive(player, now);
        if (window == null) {
            return;
        }

        // Respect the spell's profile (melee-only, magic-only, or both).
        if (!window.profile().allows(kind)) {
            return;
        }

        // Consume the window (only once) and clear cooldown for the spell that opened it.
        window = ParryState.consumeIfActive(player, now);
        if (window == null) {
            return;
        }

        try {
            ((SpellCasterEntity) player).getCooldownManager().remove(window.spellId());
        } catch (Throwable ignored) {
            // no-op
        }

// Knock attacker away on successful parry (~0.75 blocks feel).
try {
    var attackerEntity = source.getAttacker();
    if (attackerEntity instanceof LivingEntity attacker) {
        double dx = player.getX() - attacker.getX();
        double dz = player.getZ() - attacker.getZ();
        attacker.takeKnockback(0.75, dx, dz);
    }
} catch (Throwable ignored) {
    // no-op
}

        ParryEffects.onParrySuccess(player, kind, window.handSide(), amount);
        cir.setReturnValue(false);
        cir.cancel();
    }
}
