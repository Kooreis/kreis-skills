package dev.kooreis.kreisparry;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.spell_engine.internals.casting.SpellCasterEntity;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side parry window tracker + conditional cooldown.
 *
 * Behaviour:
 * - Cast opens a short parry window.
 * - If a valid hit happens during the window: window is consumed and Spell Engine cooldown is cleared.
 * - If no hit happens: when the window expires, a 2s Spell Engine cooldown is applied.
 */
public final class ParryState {
    private ParryState() {}

    public static final int WINDOW_TICKS = 10;        // 0.5s @ 20 TPS
    public static final int FAIL_COOLDOWN_TICKS = 40; // 2.0s @ 20 TPS
    public static final Identifier PARRY_SPELL_ID = Identifier.of(KreisParryMod.MOD_ID, "parry");

    /**
     * @param endTick  inclusive end tick of the parry window
     * @param handSide +1 main hand (right), -1 offhand (left)
     */
    public record Window(long endTick, int handSide) {}

    private static final ConcurrentHashMap<UUID, Window> WINDOW_BY_PLAYER = new ConcurrentHashMap<>();

    private static boolean tickingHookRegistered = false;

    /**
     * Registers the server tick hook once.
     */
    public static void ensureTickHook() {
        if (tickingHookRegistered) {
            return;
        }
        tickingHookRegistered = true;
        ServerTickEvents.END_SERVER_TICK.register(ParryState::onServerTick);
    }

    /**
     * Opens a new parry window unless one is already active.
     */
    public static boolean startIfReady(ServerPlayerEntity player, long currentTick, int durationTicks, int handSide) {
        var uuid = player.getUuid();
        var existing = WINDOW_BY_PLAYER.get(uuid);
        if (existing != null && currentTick <= existing.endTick()) {
            return false; // already active
        }
        WINDOW_BY_PLAYER.put(uuid, new Window(currentTick + Math.max(0, durationTicks), handSide));
        return true;
    }

    /**
     * Consumes the current window if active.
     */
    public static Window tryConsumeIfActive(ServerPlayerEntity player, long currentTick) {
        var uuid = player.getUuid();
        var window = WINDOW_BY_PLAYER.get(uuid);
        if (window == null) {
            return null;
        }
        if (currentTick <= window.endTick()) {
            WINDOW_BY_PLAYER.remove(uuid);
            return window;
        }
        WINDOW_BY_PLAYER.remove(uuid);
        return null;
    }

    public static void clear(ServerPlayerEntity player) {
        WINDOW_BY_PLAYER.remove(player.getUuid());
    }

    private static void onServerTick(MinecraftServer server) {
        if (WINDOW_BY_PLAYER.isEmpty()) {
            return;
        }

        for (var entry : WINDOW_BY_PLAYER.entrySet()) {
            var uuid = entry.getKey();
            var window = entry.getValue();
            var player = server.getPlayerManager().getPlayer(uuid);
            if (player == null) {
                WINDOW_BY_PLAYER.remove(uuid);
                continue;
            }

            long now = player.getWorld().getTime();
            if (now > window.endTick()) {
                // Window expired without a parry: apply fail cooldown.
                try {
                    ((SpellCasterEntity) player).getCooldownManager().set(PARRY_SPELL_ID, FAIL_COOLDOWN_TICKS);
                } catch (Throwable ignored) {
                    // If Spell Engine isn't present for some reason, just ignore.
                }
                WINDOW_BY_PLAYER.remove(uuid);
            }
        }
    }
}
