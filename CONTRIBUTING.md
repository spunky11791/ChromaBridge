# Contributing to ChromaBridge

Thanks for helping improve ChromaBridge! This project is licensed under the **MIT License** (`LICENSE`).

## Project Layout

* `common/` — Pure-Java core logic (`DiscordRelay`, `BridgeConfigStore`, `TooltipText`, `TooltipMerge`, `DeepItemData`, `PerceptualAnsiColors`, `ItemDumpFormatter`). **No Minecraft imports and no reflection** are allowed here (enforced by `CommonCoreTest`).
* `forge/1.18.2/`, `forge/1.20.1/` — Forge loader entrypoints, inventory/hotkey hooks, and native tooltip inspection (`NativeChat`, `ItemInspector`, mod adapters).
* `neoforge/1.21.1/` — NeoForge `1.21.1` loader entrypoint and `DataComponents`-based inspection.
* `fabric/1.20.1/`, `fabric/1.21.1/`, `fabric/26.4/` — Fabric loader entrypoints and `DataComponents` / NBT inspection.

## Adding Mod Compatibility

1. **Inspect the item on a dedicated server:** Hold the modded item in-game (with operator permissions) and run `/chromabridge itemdump raw` to write its complete NBT or `DataComponents` payload to `logs/chromabridge-itemdump-<item>-<timestamp>.txt`.
2. **Keep `common` pure Java:** Put reusable text, rarity, or NBT/component parsing helpers in `common/` and cover them with fast JUnit tests in `common/src/test/java/com/spunky/chromabridge/CommonCoreTest.java`.
3. **Keep loader hooks server-safe:** Dedicated servers do not load client classes (`Screen`, `Minecraft`, `LocalPlayer`). Guard optional mod reflection or API calls so missing mods or client-only tooltip methods never crash the server.
4. **Opt-in palette snapping:** `PerceptualAnsiColors` maps dark grays and custom RGBs to Discord's 8-color ANSI palette. Call it from loader wrappers only where desired (for example, `forge/1.18.2` intentionally preserves exact custom RGB values for Vault Hunters).

## Building & Testing

```bash
# Run fast pure-Java tests
./gradlew :common:test

# Build all 6 loader JARs
./gradlew build
```

## Pull Request Checklist

* `./gradlew build` passes cleanly across `common` and all six loader subprojects.
* Any new `common` helper includes a unit test in `CommonCoreTest.java`.
* No server tokens, webhook URLs, or `run/` world/config files are included in the diff.
