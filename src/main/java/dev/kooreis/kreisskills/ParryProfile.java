package dev.kooreis.kreisskills;

/**
 * Which incoming damage kinds are allowed to be parried by an active window.
 *
 * Spell mapping (by id path):
 * - kreisparry:melee_parry  -> MELEE_ONLY
 * - kreisparry:magic_parry  -> MAGIC_ONLY
 * - kreisparry:ranged_parry -> RANGED_ONLY
 * - kreisparry:parry_all    -> ALL
 */
public enum ParryProfile {
    MELEE_ONLY,
    MAGIC_ONLY,
    RANGED_ONLY,
    ALL;

    public boolean allows(ParryKind kind) {
        return switch (this) {
            case MELEE_ONLY -> kind == ParryKind.MELEE;
            case MAGIC_ONLY -> kind == ParryKind.MAGIC;
            case RANGED_ONLY -> kind == ParryKind.RANGED;
            case ALL -> true;
        };
    }
}
