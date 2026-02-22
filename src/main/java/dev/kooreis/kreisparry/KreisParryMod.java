package dev.kooreis.kreisparry;

import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import net.spell_engine.api.spell.event.SpellHandlers;

public class KreisParryMod implements ModInitializer {
    public static final String MOD_ID = "kreisparry";

    @Override
    public void onInitialize() {
        KreisParryNetwork.init();

        // Apply fail cooldown when the window expires.
        ParryState.ensureTickHook();

        // Register Spell Engine custom delivery handler.
        SpellHandlers.registerCustomDelivery(Identifier.of(MOD_ID, "parry"), ParrySpellDelivery::onDelivery);
    }
}
