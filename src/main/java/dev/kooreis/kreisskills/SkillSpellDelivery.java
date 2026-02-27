package dev.kooreis.kreisskills;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.spell_engine.api.spell.Spell;
import net.spell_engine.internals.SpellHelper;
import net.spell_engine.internals.casting.SpellCast;
import net.spell_engine.utils.AnimationHelper;

import java.util.List;

public final class SkillSpellDelivery {
    private SkillSpellDelivery() {}

    public static boolean onDelivery(World world,
                                    RegistryEntry<Spell> spellEntry,
                                    PlayerEntity caster,
                                    List<SpellHelper.DeliveryTarget> targets,
                                    SpellHelper.ImpactContext context,
                                    Vec3d targetLocation) {
        if (world.isClient()) {
            return true;
        }
        if (!(caster instanceof ServerPlayerEntity player)) {
            return true;
        }

        Identifier spellId = spellEntry.getKey().map(k -> k.getValue()).orElse(Identifier.of(KreisSkillsMod.MOD_ID, "unknown"));
        String path = spellId.getPath();
        long now = world.getTime();

        return switch (path) {
            case "magic_barrier" -> SkillsState.addBarrierStack(player);
            case "shield_bash" -> tryShieldBash(player, now);
            case "adversio" -> {
                SkillsState.toggleAdversio(player);
                yield true;
            }
            case "rapid_fire" -> {
                SkillsState.activateRapidFire(player, now);
                yield true;
            }
            case "power_shot" -> {
                SkillsState.activatePowerShot(player, now);
                yield true;
            }
            case "single_slash" -> {
                doSingleSlash(player);
                yield true;
            }
            default -> true;
        };
    }

    private static boolean tryShieldBash(ServerPlayerEntity player, long now) {
        // Must be actively using a shield
        if (!player.isUsingItem()) {
            return false;
        }
        var active = player.getActiveItem();
        if (active == null || !active.isOf(net.minecraft.item.Items.SHIELD)) {
            return false;
        }
        return SkillsState.startBash(player, now);
    }

    private static void doSingleSlash(ServerPlayerEntity player) {
        if (!(player.getWorld() instanceof ServerWorld world)) {
            return;
        }

        Vec3d forward = player.getRotationVec(1.0f);
        forward = new Vec3d(forward.x, 0.0, forward.z);
        if (forward.lengthSquared() < 1.0E-6) {
            forward = new Vec3d(0, 0, 1);
        } else {
            forward = forward.normalize();
        }

        // Launch forward (~4 blocks feel)
        player.addVelocity(forward.x * 1.10, 0.02, forward.z * 1.10);
        try {
            // Field name differs across mappings; leave best-effort.
        } catch (Throwable ignored) { }

        // Play BetterCombat animation (horizontal right)
        Identifier anim = Identifier.of(KreisSkillsMod.MOD_ID, "two_handed_slash_horizontal_right");
        AnimationHelper.sendAnimation(
                player,
                net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(player),
                SpellCast.Animation.MISC,
                anim.toString(),
                1.2f
        );

        // Cone: length 4 blocks, width ~3 blocks at end (radius 1.5)
        double maxDist = 4.0;
        double maxRadius = 1.5;
        double cosThreshold = Math.cos(Math.atan(maxRadius / maxDist)); // ~0.936

        Vec3d origin = player.getEyePos().add(0.0, -0.35, 0.0);

        Box box = player.getBoundingBox().expand(maxDist + 1.0, 2.0, maxDist + 1.0);
        var entities = world.getOtherEntities(player, box, e -> e instanceof LivingEntity);

        // In 1.21+, StatusEffectInstance prefers RegistryEntry<StatusEffect>
        RegistryEntry<StatusEffect> stun = Registries.STATUS_EFFECT
                .getEntry(Identifier.of("spell_engine", "stun"))
                .orElse(null);

        for (Entity e : entities) {
            if (!(e instanceof LivingEntity target)) {
                continue;
            }
            if (!target.isAlive()) {
                continue;
            }

            Vec3d to = target.getPos().add(0, target.getHeight() * 0.5, 0).subtract(origin);
            double dist = to.length();
            if (dist <= 0.001 || dist > maxDist) {
                continue;
            }
            Vec3d dir = to.normalize();
            double dot = dir.dotProduct(forward);
            if (dot < cosThreshold) {
                continue;
            }

            // Optional lateral clamp (helps maintain 3x4 feel)
            double lateral = Math.sqrt(Math.max(0.0, 1.0 - dot * dot)) * dist;
            if (lateral > maxRadius) {
                continue;
            }

            float dmg = (float) (target.getMaxHealth() * 0.10);
            if (dmg <= 0.0f) {
                continue;
            }

            target.damage(player.getDamageSources().playerAttack(player), dmg);

            if (stun != null) {
                target.addStatusEffect(new StatusEffectInstance(stun, 20, 0), player);
            }
        }

        // A quick client-side flourish pulse
        KreisSkillsNetwork.sendSlashBurst(player);
    }
}
