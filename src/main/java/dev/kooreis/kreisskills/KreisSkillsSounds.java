package dev.kooreis.kreisskills;

import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/**
 * Sound events for kreisparry.
 *
 * Backed by assets/kreisparry/sounds.json + assets/kreisparry/sounds/*.ogg
 */
public final class KreisSkillsSounds {
    private KreisSkillsSounds() {}

    public static final Identifier PARRY_V_ONE_ID = Identifier.of(KreisSkillsMod.MOD_ID, "parry_v_one");
    public static final Identifier PARRY_V_TWO_ID = Identifier.of(KreisSkillsMod.MOD_ID, "parry_v_two");

    public static final SoundEvent PARRY_V_ONE = SoundEvent.of(PARRY_V_ONE_ID);
    public static final SoundEvent PARRY_V_TWO = SoundEvent.of(PARRY_V_TWO_ID);

    private static boolean registered;

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        Registry.register(Registries.SOUND_EVENT, PARRY_V_ONE_ID, PARRY_V_ONE);
        Registry.register(Registries.SOUND_EVENT, PARRY_V_TWO_ID, PARRY_V_TWO);
    }
}
