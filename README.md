# Kreis Parry (Fabric 1.21.1)

A small standalone mod (`kreisparry`) that adds a **Spell Engine** spell (`kreisparry:melee_parry` / `kreisparry:magic_parry` / `kreisparry:ranged_parry` / `kreisparry:parry_all`) which opens a **0.5s parry window**.

If you get hit during the window, the hit is **canceled**, a **random parry animation** plays (4 included PlayerAnimator animations), and sparks emit from the player.

If the **Perception** mod is present on the **client**, a mild camera shake + zoom is triggered.

## Dependencies

Required (server + client):
- Fabric API
- Spell Engine
- Better Combat

Optional (client only):
- Perception (for camera shake / zoom)

## Giving the spell to a weapon

```mcfunction
/give @p minecraft:diamond_sword[
  spell_engine:spell_container={
    is_proxy:true,
    spell_ids:["kreisparry:melee_parry"]
  }
]
```

## Build

```bash
./gradlew build
```

Jar will be in `build/libs/`.
