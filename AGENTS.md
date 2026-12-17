# ChromaBridge Agent Guardrails

## Architecture & Non-Negotiables
- **Pure Java `common/`:** Never add Minecraft imports or reflection to `common/` (`CommonCoreTest` enforces this).
- **6-Loader Parity:** Always keep `forge/1.18.2`, `forge/1.20.1`, `neoforge/1.21.1`, `fabric/1.20.1`, `fabric/1.21.1`, and `fabric/26.4` in sync (including `/chromabridge` help styled with white `/command` and aqua ` - description`).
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
- **Mod-Specific `DeepItemData` Formatters (`ModComponentFormatters.java`):** Preserve handlers for `irons_spellbooks:spell_container`, `ars_nouveau:*_caster`, `silentgear:construction` / `properties`, and `sophisticated*` components (keeping raw UI/color/container keys suppressed).
- **Rarity Resolution (`ItemRarity`):** Ignore numeric-only `Rarity: <number>` lines in `fromTooltipLines` (e.g., Silent Gear numeric rarity) and preserve custom hover-name RGB colors when vanilla rarity is `COMMON`.
- **1.21.1 Attributes & Energy (`NativeChat` / `ItemInspector`):** Always run `stack.forEachModifier(...)` even when `DataComponents.ATTRIBUTE_MODIFIERS` has `showInTooltip = false`, and only append fallback `Capabilities.EnergyStorage.ITEM` (`FE`/`kFE`/`MFE`) if `Stored energy:` is not already present.

## Local Modpack Paths & Verification Rules
- **ATM10 `mods/` directory:** `/home/spunky117/DiscordIntegration/1.21.1/run-gametest/mods`
- **BMC4 v64.1 `mods/` directory (`forge/1.20.1`):** `/home/spunky117/DiscordIntegration/Mod_Compatability/Better-MC-FORGE-1201-v64.1-server/mods`
- **BMC5 v53 `mods/` directory (`neoforge/1.21.1`):** `/home/spunky117/DiscordIntegration/Mod_Compatability/BMC5Neo_ServerPack_v53/mods`
- **Targeted JAR inspection (with full-pack audit exception):** By default, inspect only the specific mod JAR(s) requested using `javap` or `cfr`; full `mods/` directory sweeps are permitted when explicitly auditing a modpack for compatibility.
- **Verification & Git:** Run `./gradlew :common:test` and `./gradlew build` after every code change; whenever loader code changes, run `./gradlew clean build` (or clean the modified loader's build directory before building) so `build/libs/*.jar` is guaranteed fresh. Never run `git push` or modify `LICENSE` unless explicitly asked.

## Recent Ground-Truth Additions (`26.4`, `PublicChatFilter`, `CompanionRelicItem`)
- **`fabric/26.4/`**: Standalone Minecraft `26.4` Fabric loader bundling Fabric API via Jar-in-Jar (`include(...)`). Guard `NativeChat.attributeLines` when native tooltips already contain `"When "` or `" x "` (plus `"Attack Damage"`/`"Attack Speed"`), and guard `NativeChat.unbreakableLines` when native tooltips already contain `"Unbreakable"`.
- **`PublicChatFilter` (`common/`)**: Outbound Minecraft -> Discord chat must remain restricted to public chat across all loaders (`EventPriority.LOWEST` + `event.isCanceled()` on Forge/NeoForge, and `PublicChatFilter.isPublicChat(...)` blocking `chat.type.team.*`, `commands.message.display.*`, `ftbteams.*`, `com.minecolonies.coremod.chat.*`, `minecolonies.chat.*`, `towntalk.*`, `[Party]`/`[Team]`/`[Colony]`/`[Town]`/`[Guild]`/`[Staff]`/`[Local]`/`[Proximity]`/`[Whisper]` headers, and FTB Teams `<Player @PartyName>` toggled party chat).
- **NeoForge `1.21.1` Logging**: Keep `relayChatItemCards` diagnostic logging gated behind `bridge.runtime.config().debugItemCards()` so console output stays silent by default.
- **Vault Hunters `CompanionRelicItem` (`forge/1.18.2`)**: `VaultHunters.java` resolves `Ancient` (`0xFFD700`), `Greedy` (`0x2ECC71`), and `Relic` (`0xD9CF43`) rarities and extracts modifier names/colors/descriptions from `VaultModifierRegistry.getOpt(...)`.
- **1.18.2 Tech/Storage `DeepItemData` Parity (`common/`)**: Preserve dedicated-server tooltip non-duplication for Mekanism (`atomic_disassembler`/`jetpack` skip duplicate energy/gas; `Inventory:` only for container/block items; `modules` formatted on MekaSuit), Sophisticated Backpacks (`inventorySlots`/`upgradeSlots` kept, `clothColor`/`borderColor`/`openTabId`/`sortBy`/`contentsUuid`/`columnsTaken` suppressed), Modular Routers (`modularrouters` formatted cleanly without `RoundRobinCounter`), and Refined Storage/Powah (`Energy` suppressed where native `appendHoverText` already emits FE).
- **1.18.2 Early Chat Guard, Powah & RS Disks**: `forge/1.18.2` `NativeChat.cards(...)` must return `List.of()` before `walk(...)` when `!hasLabel(body, rawText)` so plain chat never triggers client-only HoverEvent classloads; `DeepItemData` formats Powah `battery_*` / `energy_cell_*` / `ender_cell_*` / `ender_gate_*` / `player_transmitter_*` / `reactor_*` (`Stored: <x>/<cap> FE`, `Max I/O: <io> FE/t` in `0xAAAAAA`/`0x555555`); `NativeChat.deepItemData` queries `API.instance().getStorageDiskManager(serverLevel).get(id)` via server-safe reflection for Refined Storage disks.

## Mod JAR Bytecode & Tooltip Color Verification Rule
- **Exact RGB Color Extraction (`javap` + `en_us.json`):** Whenever reconstructing mod tooltips in `common/` or loader modules, always verify exact RGB colors from the mod JAR rather than guessing:
  1. Check `javap -c` bytecode for vanilla `ChatFormatting` / `TextFormatting` constants (`GOLD = 0xFFAA00`, `GRAY = 0xAAAAAA`, `DARK_GRAY = 0x555555`, `GREEN = 0x55FF55`, `AQUA = 0x55FFFF`, `RED = 0xFF5555`, `LIGHT_PURPLE = 0xFF55FF`, `YELLOW = 0xFFFF55`, `WHITE = 0xFFFFFF`, etc.).
  2. Check `javap -c` for literal RGB integers passed to `Style.withColor(int)` / `TextColor.fromRgb(int)` or custom rarity/tier enums.
  3. Inspect `assets/<modid>/lang/en_us.json` inside the mod JAR for embedded legacy `§` formatting codes (`§6`, `§a`, `§7`, `§b`, `§c`, `§e`, `§d`, etc.) on translation keys.

## BMC4 (`forge/1.20.1`) & BMC5 (`neoforge/1.21.1`) Modded Parity Rules
- **Never Relocate `com.google.common` in `shadowJar`:** Only relocate `com.google.protobuf` (not `com.google`) in `forge/1.20.1/build.gradle` so `net.minecraftforge.renamer` properly maps Minecraft/Forge SRG `Multimap` method descriptors (`m_41638_` / `m_7167_`).
- **BMC4 Custom Rarities (`ItemRarity.java`):** Preserve `Aether Loot` (`#55FF55`) and `Artifact` (`#E8391F`) mappings alongside `Epic` (`#FF55FF` for `cataclysm:the_incinerator`).
- **BMC4 Dedicated-Server Tooltip & Stat Parity (`forge/1.20.1`):**
  - Preserve `appendHoverTextFallback` for server-safe mod tooltips (`Cataclysm`, `Waystones`, `Mowzie's Mobs`, etc.) and `advancedNetheriteFallback` placing armor/tool perks above `When on Body:` / `When in Main Hand:` in exact in-game colors and order (`+ Pacifies Endermen` `0x00AA00` green -> `+ Pacifies Piglins` `0xFFAA00` gold -> `+ Pacifies Phantoms` `0xAAAAAA` grey on `netherite_diamond_*` armor).
  - Preserve `DiggerItem` `Mining Speed` (`0x00AA00` green), `Shield Expansion` (`When used as Shield:` `0xAAAAAA`, `Cooldown` `0x00AA00`, `Parry Window` `0x00AA00`), Sharpness `Attack Damage` bonus (`0.5 * level + 0.5`), and vanilla slot ordering (`Armor -> Armor Toughness -> Knockback Resistance`; `Attack Speed -> Attack Damage`).
- **BMC5 (`neoforge/1.21.1`) Safety & Parity:** All `BMC5` parity additions in `neoforge/1.21.1` (`aether:loot` -> `Aether Loot` `#55FF55`, `aether:valkyrie_*` `Ability: Extended Reach` `0x5555FF`/`0xAAAAAA`, Cataclysm `1.21.1` `EnumProxy<Rarity>` `cataclysm:maledictus`/`cataclysm:malgis` `#55FFFF` and `cataclysm:ignitium` `#FFAA00`, `advancedNetheriteFallback` above `When on Body:`/`When in Main Hand:`, `DiggerItem` `Mining Speed`, vanilla `1.21.1` `Attack Damage` without Sharpness addition, direct `Entity Interaction Range` without `3.0` player offset, and vanilla attribute slot ordering) must preserve existing ATM10 (`Apotheosis`, `AE2`, `Mekanism`, `Silent Gear`, `Ars Nouveau`, `Iron's Spells`) behavior untouched.

## Final BMC5 (`neoforge/1.21.1`) Ground-Truth Rules
- **`ItemRarity` `1.21.1` Custom Rarities:** Preserve `"aether:loot"` / `"AETHER_LOOT"` -> `"Aether Loot"` (`0x55FF55`), `"cataclysm:ignitium"` -> `"Ignitium"` (`0xFFAA00`), `"cataclysm:maledictus"` -> `"Maledictus"` (`0x55FFFF`), `"cataclysm:malgis"` -> `"Malgis"` (`0x55FFFF`), and `"UNCOMMON"` -> `0xFFFF55`.
- **`BMC5` `1.21.1` Tooltip & Slot Parity (`neoforge/1.21.1`):**
  - Keep `advancedNetheriteFallback` on `neoforge/1.21.1` replacing `%s` with `+` and emitting all 4 `netherite_diamond_sword` perks (`Phantom Membrane` `0xAAAAAA` -> `Gold Ingot` `0xFFAA00` -> `Gold Nugget` `0xFFAA00` -> `Ender Pearl` `0x00AA00`).
  - Keep `aetherAbilityFallback` emitting `Ability: Extended Reach` (`0x5555FF` + `0xAAAAAA`) on `aether:valkyrie_*` tools/weapons, and keep `cataclysm:*` `WARNING:` lines in green (`0x55FF55`).
  - Keep `1.21.1` weapon attribute order `Attack Damage -> Attack Speed` (without synthetic Sharpness addition) and do not add `+3.0` player base reach offset to `entity_interaction_range`.
  - Guard `NativeChat.containerSummary` in `neoforge/1.21.1/ItemInspector.java` when `appendHoverText` already emits ` x ` / `x\d+` container lines so Shulker Boxes do not duplicate contents at the bottom.
- **Prominence II (`fabric/1.20.1`) Parity Rules:**
  - Preserve `Zenith` `affix_data.rarity` resolution (`ItemRarity.apotheosis` including `ancient` `0xFF55FF`), `Zenith` `affix_data` (including `○ Empty Socket`) & `Tierify` `Tiered` & `Spell Engine` `spell_container` formatting in `ModComponentFormatters`, custom yellow/blue/pink `COMMON` title rarity resolution (`ItemRarity.vanilla`), partial `appendHoverText` `raw` preservation when client-only trailing hooks throw, `standardDataFallback` (`display.Lore`, `Unbreakable`), `artifactsFallback`, `advancedNetheriteFallback` (`1.20.1` 3-perk `netherite_diamond_sword`: Gold Ingot, Gold Nugget(s), Ender Pearl) above `When on Body:`/`When in Main Hand:`, `DiggerItem` `Mining Speed`, `Sharpness` `0.5 * level + 0.5` bonus, vanilla attribute ordering (`Attack Speed -> Attack Damage`, `Armor -> Armor Toughness -> Knockback Resistance`), and `BlockEntityTag.Items` container summary without synthetic `"Container Contents:"` prefix.
