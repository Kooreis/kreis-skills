package dev.kooreis.kreisskills;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side state for non-parry Kreis skills.
 */
public final class SkillsState {
    private SkillsState() {}

    public static final int BARRIER_MAX_STACKS = 3;
    public static final int RAPID_FIRE_DURATION_TICKS = 200; // 10s
    public static final int POWER_SHOT_DURATION_TICKS = 200; // 10s

    private static final Identifier ATTR_PULL_TIME = Identifier.of("ranged_weapon", "pull_time");
    private static final Identifier ATTR_DAMAGE = Identifier.of("ranged_weapon", "damage");

    private static final Identifier MOD_RAPID_PULL = Identifier.of(KreisSkillsMod.MOD_ID, "rapid_fire_pull_time");
    private static final Identifier MOD_POWER_PULL = Identifier.of(KreisSkillsMod.MOD_ID, "power_shot_pull_time");
    private static final Identifier MOD_POWER_DAMAGE = Identifier.of(KreisSkillsMod.MOD_ID, "power_shot_damage");

    private static final Map<UUID, PlayerData> DATA = new ConcurrentHashMap<>();

    private static boolean tickHook;

    public static void ensureTickHook() {
        if (tickHook) {
            return;
        }
        tickHook = true;
        ServerTickEvents.END_SERVER_TICK.register(SkillsState::tick);
    }

    private static void tick(MinecraftServer server) {
        var overworld = server.getOverworld();
        if (overworld == null) {
            return;
        }
        long now = overworld.getTime();

        for (var player : server.getPlayerManager().getPlayerList()) {
            var data = data(player);

            // Shield bash movement + collision
            if (data.bash != null) {
                if (now >= data.bash.endTick || data.bash.remainingDistance <= 0.0) {
                    data.bash = null;
                } else {
                    tickBash(player, data.bash);
                }
            }

            // Attribute buffs expiry
            if (data.rapidFireEndTick > 0 && now >= data.rapidFireEndTick) {
                removeModifier(player, ATTR_PULL_TIME, MOD_RAPID_PULL);
                data.rapidFireEndTick = 0;
            }
            if (data.powerShotEndTick > 0 && now >= data.powerShotEndTick) {
                removeModifier(player, ATTR_PULL_TIME, MOD_POWER_PULL);
                removeModifier(player, ATTR_DAMAGE, MOD_POWER_DAMAGE);
                data.powerShotEndTick = 0;
            }

            // Periodic barrier state sync so newly tracking clients see it.
            if (data.barrierStacks > 0) {
                if (data.nextBarrierSyncTick <= now) {
                    data.nextBarrierSyncTick = now + 20;
                    KreisSkillsNetwork.broadcastBarrierState(player, data.barrierStacks, KreisSkillsNetwork.BarrierEvent.SYNC);
                }
            }
        }
    }

    // region Barrier

    public static int getBarrierStacks(ServerPlayerEntity player) {
        return data(player).barrierStacks;
    }

    /**
     * Adds 1 barrier stack up to {@link #BARRIER_MAX_STACKS}.
     * Returns true if a stack was added.
     */
    public static boolean addBarrierStack(ServerPlayerEntity player) {
        var data = data(player);
        if (data.barrierStacks >= BARRIER_MAX_STACKS) {
            return false;
        }
        data.barrierStacks++;
        data.nextBarrierSyncTick = 0;
        KreisSkillsNetwork.broadcastBarrierState(player, data.barrierStacks, KreisSkillsNetwork.BarrierEvent.CAST);

        // Light cast sound (re-use parry v2 to avoid needing more assets)
        try {
            player.getWorld().playSound(null,
                    player.getX(), player.getBodyY(0.6), player.getZ(),
                    KreisSkillsSounds.PARRY_V_TWO,
                    SoundCategory.PLAYERS,
                    0.55f,
                    1.25f
            );
        } catch (Throwable ignored) { }

        return true;
    }

    /**
     * Consumes exactly 1 barrier stack (if present) and emits client-side visuals.
     */
    public static void consumeBarrierStack(ServerPlayerEntity player, ParryKind kind, float interceptedDamage) {
        var data = data(player);
        if (data.barrierStacks <= 0) {
            return;
        }
        data.barrierStacks = Math.max(0, data.barrierStacks - 1);
        data.nextBarrierSyncTick = 0;
        KreisSkillsNetwork.broadcastBarrierState(player, data.barrierStacks, KreisSkillsNetwork.BarrierEvent.CONSUME);

        // Small feedback shake (optional Perception)
        KreisSkillsNetwork.sendParryShake(player,
                0.18f,
                0.03f,
                0.06f,
                7.0f,
                7,
                0,
                5
        );

        // Sound: parry v2 for magic/ranged barrier consume
        try {
            float pitch = 0.98f + (player.getRandom().nextFloat() - 0.5f) * 0.10f;
            float vol = 0.70f;
            player.getWorld().playSound(null,
                    player.getX(), player.getBodyY(0.6), player.getZ(),
                    KreisSkillsSounds.PARRY_V_TWO,
                    SoundCategory.PLAYERS,
                    vol,
                    pitch
            );
        } catch (Throwable ignored) { }
    }

    // endregion

    // region Adversio

    public static boolean isAdversioEnabled(ServerPlayerEntity player) {
        return data(player).adversioEnabled;
    }

    public static void toggleAdversio(ServerPlayerEntity player) {
        var data = data(player);
        data.adversioEnabled = !data.adversioEnabled;
        KreisSkillsNetwork.sendAdversioState(player, data.adversioEnabled);

        // Tiny audio cue
        try {
            player.getWorld().playSound(null,
                    player.getX(), player.getBodyY(0.6), player.getZ(),
                    (data.adversioEnabled ? KreisSkillsSounds.PARRY_V_ONE : KreisSkillsSounds.PARRY_V_TWO),
                    SoundCategory.PLAYERS,
                    0.45f,
                    (data.adversioEnabled ? 0.85f : 1.15f)
            );
        } catch (Throwable ignored) { }
    }

    // endregion

    // region Shield Bash

    public static boolean isBashing(ServerPlayerEntity player, long now) {
        var bash = data(player).bash;
        return bash != null && now < bash.endTick && bash.remainingDistance > 0.0;
    }

    public static boolean startBash(ServerPlayerEntity player, long now) {
        var data = data(player);
        if (data.bash != null) {
            return false;
        }

        Vec3d dir = player.getRotationVec(1.0f);
        dir = new Vec3d(dir.x, 0.0, dir.z);
        if (dir.lengthSquared() < 1.0E-6) {
            dir = new Vec3d(0, 0, 1);
        } else {
            dir = dir.normalize();
        }

        data.bash = new BashState(now + 6, dir, 3.0);

        // Small forward impulse immediately
        player.addVelocity(dir.x * 0.75, 0.0, dir.z * 0.75);

        // Visual cue
        KreisSkillsNetwork.sendBashBurst(player);

        return true;
    }

    private static void tickBash(ServerPlayerEntity player, BashState bash) {
        if (!(player.getWorld() instanceof ServerWorld world)) {
            return;
        }

        // Move forward in small steps until we cover ~3 blocks.
        double step = Math.min(0.60, bash.remainingDistance);
        bash.remainingDistance -= step;
        player.setVelocity(bash.direction.x * step, player.getVelocity().y, bash.direction.z * step);

        // Knock back enemies we collide with during the dash.
        Box hitBox = player.getBoundingBox().expand(0.9, 0.4, 0.9).offset(bash.direction.multiply(0.45));
        var entities = world.getOtherEntities(player, hitBox, e -> e instanceof LivingEntity);
        for (var e : entities) {
            if (!(e instanceof LivingEntity living)) {
                continue;
            }
            if (!living.isAlive()) {
                continue;
            }
            if (living == player) {
                continue;
            }
            if (bash.hitEntityIds.contains(living.getId())) {
                continue;
            }
            bash.hitEntityIds.add(living.getId());

            // Approx ~3 blocks knockback
            Vec3d away = living.getPos().subtract(player.getPos());
            away = new Vec3d(away.x, 0.0, away.z);
            if (away.lengthSquared() < 1.0E-6) {
                away = bash.direction.multiply(-1);
            } else {
                away = away.normalize();
            }
            living.takeKnockback(1.65, away.x, away.z);
        }
    }

    // endregion

    // region Rapid Fire / Power Shot

    public static void activateRapidFire(ServerPlayerEntity player, long now) {
        var data = data(player);
        // Mutually exclusive with power shot
        if (data.powerShotEndTick > 0) {
            removeModifier(player, ATTR_PULL_TIME, MOD_POWER_PULL);
            removeModifier(player, ATTR_DAMAGE, MOD_POWER_DAMAGE);
            data.powerShotEndTick = 0;
        }

        applyModifier(player, ATTR_PULL_TIME, MOD_RAPID_PULL, -0.50, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        data.rapidFireEndTick = now + RAPID_FIRE_DURATION_TICKS;

        KreisSkillsNetwork.sendBuffPulse(player);
    }

    public static void activatePowerShot(ServerPlayerEntity player, long now) {
        var data = data(player);
        // Mutually exclusive with rapid fire
        if (data.rapidFireEndTick > 0) {
            removeModifier(player, ATTR_PULL_TIME, MOD_RAPID_PULL);
            data.rapidFireEndTick = 0;
        }

        applyModifier(player, ATTR_PULL_TIME, MOD_POWER_PULL, 1.50, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL); // 2.5x
        applyModifier(player, ATTR_DAMAGE, MOD_POWER_DAMAGE, 15.00, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);   // 16x
        data.powerShotEndTick = now + POWER_SHOT_DURATION_TICKS;

        KreisSkillsNetwork.sendBuffPulse(player);
    }

    // endregion

    // region Helpers

    private static PlayerData data(ServerPlayerEntity player) {
        return DATA.computeIfAbsent(player.getUuid(), u -> new PlayerData());
    }

    private static void applyModifier(ServerPlayerEntity player,
                                      Identifier attributeId,
                                      Identifier modifierId,
                                      double value,
                                      EntityAttributeModifier.Operation operation) {
        try {
            var entryOpt = net.minecraft.registry.Registries.ATTRIBUTE.getEntry(attributeId);
            if (entryOpt.isEmpty()) {
                return;
            }
            var entry = entryOpt.get();
            var container = player.getAttributes();
            EntityAttributeInstance inst = container.getCustomInstance(entry);
            if (inst == null) {
                return;
            }

            inst.removeModifier(modifierId);
            inst.addTemporaryModifier(new EntityAttributeModifier(modifierId, value, operation));
        } catch (Throwable ignored) {
        }
    }

    private static void removeModifier(ServerPlayerEntity player,
                                       Identifier attributeId,
                                       Identifier modifierId) {
        try {
            var entryOpt = net.minecraft.registry.Registries.ATTRIBUTE.getEntry(attributeId);
            if (entryOpt.isEmpty()) {
                return;
            }
            var container = player.getAttributes();
            EntityAttributeInstance inst = container.getCustomInstance(entryOpt.get());
            if (inst != null) {
                inst.removeModifier(modifierId);
            }
        } catch (Throwable ignored) {
        }
    }

    // endregion

    private static final class PlayerData {
        int barrierStacks = 0;
        long nextBarrierSyncTick = 0;

        boolean adversioEnabled = false;

        long rapidFireEndTick = 0;
        long powerShotEndTick = 0;

        BashState bash = null;
    }

    private static final class BashState {
        final long endTick;
        final Vec3d direction;
        double remainingDistance;
        final Set<Integer> hitEntityIds = new HashSet<>();

        private BashState(long endTick, Vec3d direction, double remainingDistance) {
            this.endTick = endTick;
            this.direction = direction;
            this.remainingDistance = remainingDistance;
        }
    }
}
