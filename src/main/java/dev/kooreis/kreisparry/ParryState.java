package dev.kooreis.kreisparry;

import net.minecraft.server.network.ServerPlayerEntity;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side parry window tracker.
 *
 * Stores an end tick per player UUID. The window is "consumed" on the first hit.
 */
public final class ParryState {
    private ParryState() {}

    private static final ConcurrentHashMap<UUID, Long> END_TICK_BY_PLAYER = new ConcurrentHashMap<>();

    public static void start(ServerPlayerEntity player, long currentTick, int durationTicks) {
        END_TICK_BY_PLAYER.put(player.getUuid(), currentTick + Math.max(0, durationTicks));
    }

    /**
     * @return true if the player was in an active window (and the window was consumed)
     */
    public static boolean tryConsumeIfActive(ServerPlayerEntity player, long currentTick) {
        var uuid = player.getUuid();
        var end = END_TICK_BY_PLAYER.get(uuid);
        if (end == null) {
            return false;
        }
        if (currentTick <= end) {
            END_TICK_BY_PLAYER.remove(uuid);
            return true;
        }
        // Expired
        END_TICK_BY_PLAYER.remove(uuid);
        return false;
    }

    public static void clear(ServerPlayerEntity player) {
        END_TICK_BY_PLAYER.remove(player.getUuid());
    }
}
