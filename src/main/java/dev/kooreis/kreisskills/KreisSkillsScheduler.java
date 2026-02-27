package dev.kooreis.kreisskills;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Tiny server tick scheduler used for delayed sound "echoes".
 */
public final class KreisSkillsScheduler {
    private KreisSkillsScheduler() {}

    private static boolean tickHookRegistered = false;

    public static void ensureTickHook() {
        if (tickHookRegistered) {
            return;
        }
        tickHookRegistered = true;
        ServerTickEvents.END_SERVER_TICK.register(KreisSkillsScheduler::onServerTick);
    }

    private record SoundTask(
            long executeTick,
            RegistryKey<net.minecraft.world.World> worldKey,
            Vec3d pos,
            SoundEvent sound,
            SoundCategory category,
            float volume,
            float pitch
    ) {}

    private static final ConcurrentLinkedQueue<SoundTask> SOUND_TASKS = new ConcurrentLinkedQueue<>();

    public static void scheduleSound(ServerWorld world,
                                     long executeTick,
                                     Vec3d pos,
                                     SoundEvent sound,
                                     SoundCategory category,
                                     float volume,
                                     float pitch) {
        SOUND_TASKS.add(new SoundTask(executeTick, world.getRegistryKey(), pos, sound, category, volume, pitch));
    }

    private static void onServerTick(MinecraftServer server) {
        if (SOUND_TASKS.isEmpty()) {
            return;
        }

        // Use overworld time as the scheduling clock.
        long now = server.getOverworld().getTime();

        // ConcurrentLinkedQueue iterators do not support remove; process with poll + requeue.
        int safety = SOUND_TASKS.size();
        for (int i = 0; i < safety; i++) {
            SoundTask task = SOUND_TASKS.poll();
            if (task == null) {
                return;
            }
            if (now < task.executeTick()) {
                SOUND_TASKS.add(task);
                continue;
            }

            ServerWorld world = server.getWorld(task.worldKey());
            if (world == null) {
                continue;
            }
            world.playSound(null,
                    task.pos().x,
                    task.pos().y,
                    task.pos().z,
                    task.sound(),
                    task.category(),
                    task.volume(),
                    task.pitch()
            );
        }
    }
}
