# ChromaBridge Agent Guardrails

## Architecture & Non-Negotiables
- **Pure Java `common/`:** Never add Minecraft imports or reflection to `common/` (`CommonCoreTest` enforces this).
- **5-Loader Parity:** Always keep `forge/1.18.2`, `forge/1.20.1`, `neoforge/1.21.1`, `fabric/1.20.1`, and `fabric/1.21.1` in sync.
- **Color Mapping (`PerceptualAnsiColors`):** Opt-in per loader only. Do NOT apply `PerceptualAnsiColors` to `forge/1.18.2` because Vault Hunters uses exact custom RGB colors.
- **Tooltip Merging (`TooltipMerge`):** Preserve `slot:`-scoped deduplication and trailing empty slot-header trimming (`When on Head:`, `When on Body:`, `When on Legs:`, `When on Feet:`).
- **Attribute Labels:** Preserve `cleanAttributeName` stripping `attribute.name.generic.` / `attribute.name.` / `attribute.` fallback keys.
- **Raw Item Dumps:** Keep `/chromabridge itemdump raw` writing full payloads to `logs/chromabridge-itemdump-<item>-<timestamp>.txt`.
- **Dedicated-Server Safety:** Never call client-only classes (`Screen`, `Minecraft`, `LocalPlayer`) from server tooltip paths; guard unbracketed chat early in `cards(...)`.

## Verification & Git Rules
- Run `./gradlew :common:test` and `./gradlew build` after every code change.
- Never run `git push` or modify `LICENSE` unless explicitly asked.

## Local Modpack Paths & Inspection Rules
- **ATM10 `mods/` directory:** `/home/spunky117/DiscordIntegration/1.21.1/run-gametest/mods`
- **Targeted JAR inspection only:** Never scan or bulk-decompile the entire `mods/` folder. Inspect only the specific mod JAR requested (e.g., `irons_spellbooks`, `ars_nouveau`, `silentgear`, `sophisticatedbackpacks`) using `javap` or `cfr`.
