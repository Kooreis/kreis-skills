package dev.kooreis.kreisskills;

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
 * - Casting opens a short parry window.
 * - If a valid hit happens during the window:
 *   - damage is cancelled
 *   - window is consumed
 *   - Spell Engine cooldown is cleared (for the spell that opened the window)
 * - If NO valid hit happens:
 *   - when the window expires, a 2s Spell Engine cooldown is applied (for the spell that opened the window)
 */
public final class ParryState {
    private ParryState() {}

    public static final int WINDOW_TICKS = 10;        // 0.5s @ 20 TPS
    public static final int FAIL_COOLDOWN_TICKS = 40; // 2.0s @ 20 TPS

    /**
     * @param endTick  inclusive end tick of the parry window
     * @param handSide +1 main hand (right), -1 offhand (left)
     * @param spellId  the Spell Engine spell id that opened this window (cooldown applies to this id)
     * @param profile  which damage kinds this window may parry
     */
    public record Window(long endTick, int handSide, Identifier spellId, ParryProfile profile) {}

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
    public static boolean startIfReady(ServerPlayerEntity player,
                                       long currentTick,
                                       int durationTicks,
                                       int handSide,
                                       Identifier spellId,
                                       ParryProfile profile) {
        var uuid = player.getUuid();
        var existing = WINDOW_BY_PLAYER.get(uuid);
        if (existing != null && currentTick <= existing.endTick()) {
            return false; // already active
        }
        WINDOW_BY_PLAYER.put(uuid, new Window(currentTick + Math.max(0, durationTicks), handSide, spellId, profile));
        return true;
    }

    /**
     * Returns the current window if active (does not consume).
     */
    public static Window peekIfActive(ServerPlayerEntity player, long currentTick) {
        var window = WINDOW_BY_PLAYER.get(player.getUuid());
        if (window == null) {
            return null;
        }
        if (currentTick <= window.endTick()) {
            return window;
        }
        WINDOW_BY_PLAYER.remove(player.getUuid());
        return null;
    }

    /**
     * Consumes the current window if active.
     */
    public static Window consumeIfActive(ServerPlayerEntity player, long currentTick) {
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
                // Window expired without a parry: apply fail cooldown for *that spell id*.
                try {
                    ((SpellCasterEntity) player).getCooldownManager().set(window.spellId(), FAIL_COOLDOWN_TICKS);
                } catch (Throwable ignored) {
                    // Spell Engine absent or API changed.
                }
                WINDOW_BY_PLAYER.remove(uuid);
            }
        }
    }
}
