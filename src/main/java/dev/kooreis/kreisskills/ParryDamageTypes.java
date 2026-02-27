package dev.kooreis.kreisskills;

import net.minecraft.entity.damage.DamageSource;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.Identifier;

import java.util.Set;

/**
 * DamageType classification for parry behaviour.
 *
 * The identifiers here correspond to DamageType registry IDs.
 */
public final class ParryDamageTypes {
    private ParryDamageTypes() {}

    private static Identifier id(String s) {
        return Identifier.of(s);
    }

    public static final Set<Identifier> MELEE = Set.of(
            id("deeperdarker:bite"),
            id("soulsweapons:bleed"),
            id("formidulus:claw"),
            id("dummmmmmy:critical"),
            id("bookshelf:fake_player"),
            id("soulsweapons:freyr_sword"),
            id("minecraft:mob_attack"),
            id("minecraft:mob_attack_no_aggro"),
            id("mutantmonsters:mutant_skeleton_shatter"),
            id("mutantmonsters:mutant_zombie_seismic_wave"),
            id("mutantmonsters:piercing_mob_attack"),
            id("minecraft:player_attack"),
            id("mutantmonsters:player_seismic_wave"),
            id("minecraft:sting"),
            id("minecraft:thorns"),
            id("formidulus:trample")
    );

    public static final Set<Identifier> MAGIC = Set.of(
            id("spell_power:arcane"),
            id("soulsweapons:beam"),
            id("minecraft:dragon_breath"),
            id("soulsweapons:dragon_mist"),
            id("mutantmonsters:endersoul_fragment_explosion"),
            id("spell_power:fire"),
            id("spell_power:frost"),
            id("spell_power:generic"),
            id("spell_power:healing"),
            id("minecraft:indirect_magic"),
            id("formidulus:lantern"),
            id("spell_power:lightning"),
            id("minecraft:magic"),
            id("soulsweapons:magic_damage_bypass_cooldown"),
            id("soulsweapons:obliterated"),
            id("soulsweapons:oblivion"),
            id("soulsweapons:player_fire"),
            id("soulsweapons:player_lightning"),
            id("deeperdarker:ring"),
            id("formidulus:sacrifice"),
            id("formidulus:scorch"),
            id("soulsweapons:shadow_orb"),
            id("formidulus:soul"),
            id("spell_power:soul"),
            id("executiveorders:starstruck"),
            id("executiveorders:unraveled"),
            id("minecraft:wither")
    );

    public static final Set<Identifier> RANGED = Set.of(
            id("minecraft:arrow"),
            id("minecraft:fireball"),
            id("minecraft:fireworks"),
            id("minecraft:mob_projectile"),
            id("minecraft:sonic_boom"),
            id("minecraft:spit"),
            id("minecraft:thrown"),
            id("minecraft:trident"),
            id("minecraft:unattributed_fireball"),
            id("minecraft:wind_charge"),
            id("minecraft:wither_skull")
    );

    public static ParryKind kindFor(DamageSource source) {
        var typeId = typeId(source);
        if (typeId == null) {
            return null;
        }
        if (MELEE.contains(typeId)) {
            return ParryKind.MELEE;
        }
        if (MAGIC.contains(typeId)) {
            return ParryKind.MAGIC;
        }
        if (RANGED.contains(typeId)) {
            return ParryKind.RANGED;
        }
        return null;
    }

    public static Identifier typeId(DamageSource source) {
        try {
            var keyOpt = source.getTypeRegistryEntry().getKey();
            return keyOpt.map(RegistryKey::getValue).orElse(null);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
