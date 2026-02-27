package dev.kooreis.kreisskills;

import net.fabricmc.api.ModInitializer;
import net.minecraft.util.Identifier;
import net.spell_engine.api.spell.event.SpellHandlers;

public class KreisSkillsMod implements ModInitializer {
    public static final String MOD_ID = "kreis-skills";

    @Override
    public void onInitialize() {
        KreisSkillsNetwork.init();

        // Custom sound events (assets/kreis-skills/sounds.json)
        KreisSkillsSounds.register();

        // Tick hooks for cooldown application / timed skill expiry.
        ParryState.ensureTickHook();
        KreisSkillsScheduler.ensureTickHook();
        SkillsState.ensureTickHook();

        // Spell Engine custom delivery handlers
        SpellHandlers.registerCustomDelivery(Identifier.of(MOD_ID, "parry"), ParrySpellDelivery::onDelivery);
        SpellHandlers.registerCustomDelivery(Identifier.of(MOD_ID, "skill"), SkillSpellDelivery::onDelivery);
    }
}
