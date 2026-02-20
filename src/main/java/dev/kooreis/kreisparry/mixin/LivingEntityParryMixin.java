package dev.kooreis.kreisparry.mixin;

import dev.kooreis.kreisparry.ParryEffects;
import dev.kooreis.kreisparry.ParryState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;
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

        // Only parry actual attacks (melee / projectile) that have an attacker.
        if (source.getAttacker() == null) {
            return;
        }

        long now = player.getWorld().getTime();
        if (!ParryState.tryConsumeIfActive(player, now)) {
            return;
        }

        // Cancel the incoming hit and trigger parry feedback.
        ParryEffects.onParrySuccess(player);
        cir.setReturnValue(false);
        cir.cancel();
    }
}
