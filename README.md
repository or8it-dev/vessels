# Vessels (Fabric 1.21.1)

Six deity vessels (Oceans, Flame, Earth, Space, Blood, Light) as a Fabric mod. Requires Fabric API, Fabric Language Kotlin and Veil.

## Build
1. Open in IntelliJ (JDK 21) and let Gradle import, or run `gradle wrapper` once, then `./gradlew build`.
2. The jar is in `build/libs/`. Drop it in `mods/` with Fabric API, Fabric Language Kotlin and Veil (Fabric 1.21.1).
3. Dev client: `./gradlew runClient`.

## Controls
R = ability, G = secondary (rebindable). Left click with the Blood Gem fires banked Brimstone. Config: `config/vessels.json`.

## Light wings
Blessed Wings are a registered item (`vessels:blessed_wings`, `BlessedWingsItem`) using Fabric's `FabricElytraItem` for gliding. `ElytraLayerMixin` makes the elytra layer draw it with `textures/entity/blessed_wings.png`.

## Unverified (never compiled in the sandbox)
`FabricElytraItem.useCustomElytra`, the `ItemStack.is` redirect in ElytraLayer.render, Fabric attachment builder (`copyOnDeath`), `ServerEntityWorldChangeEvents`, `ClientPreAttackCallback`, `WorldRenderEvents.LAST` accessors, `HudRenderCallback`, the mixin targets/descriptors (Block.getDrops, LivingEntity.onEffectAdded, ThrownEnderpearl.onHit, ThrownPotion.onHit, Player.drop, ElytraLayer.render), Veil artifact `foundry.veil:veil-fabric-1.21.1:4.0.0`, FLK and Fabric API version strings, Loom `1.16-SNAPSHOT`. Paste any errors and they will be fixed.
