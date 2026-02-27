package dev.kooreis.kreisskills;

import net.minecraft.entity.Entity;

import java.lang.reflect.Method;

/**
 * Optional integration with the Perception mod.
 *
 * <p>Perception is declared as a <em>recommended</em> dependency in fabric.mod.json,
 * so we must not hard-link Perception classes in bytecode. Reflection keeps the
 * mod loadable when Perception isn't installed.</p>
 */
public final class PerceptionCompat {
    private PerceptionCompat() {}

    public static void tryShake(Entity target,
                                float rotationAmplitude,
                                float offsetAmplitude,
                                float fovAmplitude,
                                float speed,
                                int durationTicks,
                                int fadeInTicks,
                                int fadeOutTicks) {
        try {
            // it.hurts.octostudios.perception.common.modules.shake.Shake
            Class<?> shakeClass = Class.forName("it.hurts.octostudios.perception.common.modules.shake.Shake");
            Method builderMethod = shakeClass.getMethod("builder", Entity.class);
            Object builder = builderMethod.invoke(null, target);

            // Builder chain
            builder = builder.getClass().getMethod("amplitude", float.class, float.class, float.class)
                    .invoke(builder, rotationAmplitude, offsetAmplitude, fovAmplitude);
            builder = builder.getClass().getMethod("speed", float.class)
                    .invoke(builder, speed);
            builder = builder.getClass().getMethod("duration", int.class)
                    .invoke(builder, durationTicks);
            builder = builder.getClass().getMethod("fadeInTime", int.class)
                    .invoke(builder, fadeInTicks);
            builder = builder.getClass().getMethod("fadeOutTime", int.class)
                    .invoke(builder, fadeOutTicks);

            // Some Perception versions expose rangeMultiplier(float). If it's not present, just skip.
            try {
                builder = builder.getClass().getMethod("rangeMultiplier", float.class)
                        .invoke(builder, 1.0f);
            } catch (NoSuchMethodException ignored) {
                // no-op
            }

            Object shake = builder.getClass().getMethod("build").invoke(builder);

            // it.hurts.octostudios.perception.common.modules.shake.ShakeManager.add(shake)
            Class<?> shakeManagerClass = Class.forName("it.hurts.octostudios.perception.common.modules.shake.ShakeManager");
            Method addMethod = shakeManagerClass.getMethod("add", shakeClass);
            addMethod.invoke(null, shake);
        } catch (Throwable ignored) {
            // If Perception changes API or isn't present, we simply do nothing.
        }
    }
}
