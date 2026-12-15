# ChromaBridge Project Guidelines (Mandatory for AI Agents)

## 1. Repository Architecture & Reference Loaders
ChromaBridge is a multi-loader Minecraft <-> Discord chat & ANSI item-card bridge targeting:
- `common/` — Shared Discord JDA/gateway runtime, ANSI rendering (`AnsiText`, `PerceptualAnsiColors`, `TooltipText`), item fallback merging (`TooltipMerge`, `DeepItemData`, `ItemRarity`), and chat filtering (`PublicChatFilter`).
- `forge/1.18.2/` — Reference implementation for **Vault Hunters 3rd Edition** (`the_vault` reflection in `VaultHunters.java` & `ItemInspector.java`, including Vault Gear, Jewels, Charms, Trinkets, Etchings, Card Decks, Companions, and Companion Relics).
- `neoforge/1.21.1/` — Reference implementation for **modded 1.21.1 (ATM10)** (`ItemInspector.java`, `ChromaBridgeNeoForge.java`, Mixin chat item-card hook).
- `forge/1.20.1/`, `fabric/1.20.1/`, `fabric/1.21.1/` — Standard modded/vanilla `1.20.1` and `1.21.1` loaders.
- `fabric/26.4/` — Standalone Minecraft `26.4` Fabric loader (bundles Fabric API via Jar-in-Jar; guards against duplicate native `When `, ` x `, and `Unbreakable` lines).

## 2. Mandatory Guardrails (Prevent Regressions)
1. **Never revert or overwrite committed fixes** across `common/`, `forge/`, `neoforge/`, or `fabric/` when adding a new loader or mod integration. Inspect `git log -n 10` and `git status` before editing.
2. **Treat `forge/1.18.2`, `neoforge/1.21.1`, and `fabric/26.4` as the UI/ANSI parity baselines** when porting to new Minecraft versions (such as `forge/1.16.5` for RAD2).
3. **Preserve `PublicChatFilter` & canceled-event guards:** Outbound Minecraft -> Discord chat must remain restricted to public chat (`EventPriority.LOWEST` + `event.isCanceled()` on Forge/NeoForge, and `PublicChatFilter.isPublicChat(...)` across all loaders so FTB Teams `<Player @Party>` chat, `[Party]`/`[Team]`/`[Colony]` channels, `/teammsg`, and whispers never leak to Discord).
4. **Keep debug logs silent by default:** Only emit per-message diagnostic logs when `debug_item_cards = true` in `chromabridge.toml`.
5. **No parallel `delegateBuild` tasks:** Run `./gradlew :common:test` and build subprojects sequentially (or via a single root `./gradlew build`) because nested `delegateBuild` tasks share `common/build/libs/`.

## 3. Verification Requirement
Before finishing any code change:
1. Run `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :common:test` and ensure all JUnit tests pass.
2. Build the modified loader target(s) (`Java 17` for `1.18.2`/`1.20.1`, `Java 21` for `1.21.1`/`26.4`).
3. Summarize exact file changes and test results cleanly.
