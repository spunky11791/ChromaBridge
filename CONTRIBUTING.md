# Contributing to ChromaBridge

Thanks for helping improve ChromaBridge! This project is licensed under the **MIT License** (`LICENSE`).

## Project Layout

- `common/` — Pure-Java core (`DiscordRelay`, `DiscordStatusPins`, `BridgeConfigStore`, `PublicChatFilter`, `TooltipText`, `TooltipMerge`, `DeepItemData`, `ModComponentFormatters`, `PerceptualAnsiColors`, `ItemDumpFormatter`). **No Minecraft imports or reflection** are allowed here (`CommonCoreTest` enforces this).
- `forge/1.18.2/`, `forge/1.20.1/` — Forge entrypoints, commands, chat/hotkey hooks, and server-side item inspection (`NativeChat`, `ItemInspector`, modpack adapters).
- `neoforge/1.21.1/` — NeoForge `1.21.1` entrypoint and `DataComponents`-based inspection.
- `fabric/1.20.1/`, `fabric/1.21.1/`, `fabric/26.4/` — Fabric entrypoints and NBT / `DataComponents` inspection.

## Adding Mod Compatibility

1. **Inspect the item on a dedicated server:** Hold the item with operator permissions and run `/chromabridge itemdump raw` to write its full NBT or `DataComponents` payload to `logs/chromabridge-itemdump-<item>-<timestamp>.txt`.
2. **Keep `common/` pure Java:** Put reusable text, rarity, or component/NBT formatters in `common/` (`ModComponentFormatters.java`, `ItemRarity.java`, etc.) and add unit tests in `common/src/test/java/com/spunky/chromabridge/CommonCoreTest.java`.
3. **Keep loader hooks server-safe:** Dedicated servers do not load client classes (`Screen`, `Minecraft`, `LocalPlayer`). Guard optional mod APIs and reflection with `ModList`/`FabricLoader` checks and `Throwable` isolation (rethrowing `VirtualMachineError`) so missing mods or client-only tooltip code never crashes the server.
4. **Opt-in ANSI palette mapping:** `PerceptualAnsiColors` maps custom RGBs to Discord's 8-color ANSI palette. Enable it per loader only where desired (`forge/1.18.2` intentionally keeps exact custom RGB values for Vault Hunters).

## Building & Testing

```bash
# Run pure-Java unit tests
./gradlew :common:test

# Clean and build all 6 loader JARs
./gradlew clean build
```

## Pull Request Checklist

- `./gradlew :common:test` and `./gradlew build` pass cleanly across `common` and all six loader subprojects.
- Any new `common/` helper includes unit tests in `CommonCoreTest.java` (or `PublicChatFilterTest.java`).
- No Discord bot tokens, channel IDs, webhook URLs, personal paths, or `run/`/`logs/`/`config/` artifacts are included in the diff.
