# ChromaBridge Agent Guardrails

## Architecture & Non-Negotiables
- **Pure Java `common/`:** Never add Minecraft imports or reflection to `common/` (`CommonCoreTest` enforces this).
- **5-Loader Parity:** Always keep `forge/1.18.2`, `forge/1.20.1`, `neoforge/1.21.1`, `fabric/1.20.1`, and `fabric/1.21.1` in sync.
- **Color Mapping (`PerceptualAnsiColors`):** Opt-in per loader only. Do NOT apply `PerceptualAnsiColors` to `forge/1.18.2` because Vault Hunters relies on exact custom RGB colors.
- **Tooltip Merging (`TooltipMerge`):** Preserve `slot:`-scoped deduplication and trailing empty slot-header trimming (`When on Head:`, `When on Body:`, `When on Legs:`, `When on Feet:`).
- **Attribute Labels:** Preserve `cleanAttributeName` stripping `attribute.name.generic.` / `attribute.name.` / `attribute.` fallback keys.
- **Raw Item Dumps (`ItemDumpFormatter`):** Keep `/chromabridge itemdump raw` writing full payloads to `logs/chromabridge-itemdump-<item>-<timestamp>.txt`.
- **Dedicated-Server Safety:** Never call client-only classes (`Screen`, `Minecraft`, `LocalPlayer`) from server tooltip paths; guard unbracketed chat early in `cards(...)`.

## Vault Hunters (`forge/1.18.2`) Rules
- **Dedicated-Server Vault Reflection (`VaultHunters.java`):** Preserve server-safe reflection for `VaultGearData` (`IMPLICIT`, `PREFIX`, `SUFFIX`, `UNIDENTIFIED`, `VaultLevelItem`, `Soulbound`), `CardDeck` / `CardItem` (`filterCardLines`), `VaultCharm` (`charmReputationDisplay`), `Etching`, `Companion`, `CharmPrefix`, and `Pouch` (`pouchLines`).
- **Vault Rarity Palette (`ItemRarity.vaultNameForColor`):** Preserve exact `the_vault` RGB mappings (`Scrappy`, `Common`, `Rare`, `Epic`, `Omega`, `Unique`, `Special`, `Chaotic`, `Legendary`) and `toolMaterialResult` tier colors.
- **Vault NBT Blob Filtering (`DeepItemData`):** Keep `geardata` and internal `the_vault` array/UUID keys suppressed so Vault Gear, Jewels, Cards, and Crystals never dump raw binary blobs.

## ATM10 & Modded `1.21.1` Rules
- **Non-Vanilla `DataComponents` (`NativeChat.encodeComponentValue`):** Keep non-`minecraft:` / non-`apotheosis:` `DataComponents` encoded via `NbtOps.INSTANCE` into `DeepItemData` across `neoforge/1.21.1` and `fabric/1.21.1`.
- **Mod-Specific `DeepItemData` Formatters (`tryFormatModComponent`):** Preserve handlers for `irons_spellbooks:spell_container`, `ars_nouveau:*_caster`, `silentgear:construction` / `properties`, and `sophisticated*` components (keeping raw UI/color/container keys suppressed).
- **Rarity Resolution (`ItemRarity`):** Ignore numeric-only `Rarity: <number>` lines in `fromTooltipLines` (e.g., Silent Gear numeric rarity) and preserve custom hover-name RGB colors when vanilla rarity is `COMMON`.
- **1.21.1 Attributes & Energy (`NativeChat` / `ItemInspector`):** Always run `stack.forEachModifier(...)` even when `DataComponents.ATTRIBUTE_MODIFIERS` has `showInTooltip = false`, and only append fallback `Capabilities.EnergyStorage.ITEM` (`FE`/`kFE`/`MFE`) if `Stored energy:` is not already present.

## Local Modpack Paths & Verification Rules
- **ATM10 `mods/` directory:** `/home/spunky117/DiscordIntegration/1.21.1/run-gametest/mods`
- **Targeted JAR inspection only:** Never scan or bulk-decompile an entire `mods/` folder. Inspect only the specific mod JAR requested using `javap` or `cfr`.
- **Verification & Git:** Run `./gradlew :common:test` and `./gradlew build` after every code change. Never run `git push` or modify `LICENSE` unless explicitly asked.
