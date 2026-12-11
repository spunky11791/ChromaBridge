# ChromaBridge

ChromaBridge connects a modded Minecraft server to one Discord text channel. It observes server chat and selected game events, then sends them to Discord through a bot. Discord messages are rendered in-game with a blue `[Discord]` tag. The relay is server-side; players do not need to install the mod on their client.

## Supported servers

| Loader | Minecraft |
| --- | --- |
| Forge | 1.18.2 |
| Forge | 1.20.1 |
| NeoForge | 1.21.1 |
| Fabric | 1.20.1 |
| Fabric | 1.21.1 |

## Discord setup

1. Create a Discord application and bot, then invite it to the server with permission to view the channel, send messages, embed links, use application commands, and manage messages if pinned status is enabled.
2. Enable the Message Content and Server Members privileged intents in the Discord Developer Portal.
3. Start the Minecraft server once to create `config/chromabridge.toml`, stop it, and enter the bot token and channel ID. Keep the token private.
4. Start the server again. The relay connects when credentials are valid. A webhook URL is optional; it lets player messages use the player's name and avatar.

The bot token and channel ID are required. `default_language` is used when the server cannot read a player's negotiated locale. Supported locale files are bundled for `en_us`, `es_es`, `es_mx`, `pt_br`, `fr_fr`, `de_de`, `it_it`, `ru_ru`, `uk_ua`, `pl_pl`, `tr_tr`, `ja_jp`, `ko_kr`, `zh_cn`, `zh_tw`, `nl_nl`, and `sv_se`.

`announce_connection_status` defaults to `false`. When enabled, Discord relay disconnect/reconnect transitions are logged to the server console and sent in-game only to online operators (permission level 2); regular players do not receive them. `footer_note` is optional text appended to outbound Discord chat, event, status, item-card, and item-details messages. It is bounded to Discord's message/embed limits. Pinned player status is controlled by `enable_pinned_status` and is disabled by default; enabling it requires the bot's Manage Messages permission.

`invite_url` configures the public `/discord` command. `/discord` is enabled by default; set `enable_discord_command = false` to disable it if another mod or plugin owns that command name.

Bot-authored item-card and status embed authors use the player's plain profile username. `use_angle_bracket_chat_names` controls relayed player chat: when enabled, the full display name (including Unicode rank icons) is rendered as `<FullDisplayName> message`; operators can toggle it with `/chromabridge mdchatname on|off`.

## Commands

All players can use `/chromabridge status` and `/discord`. Operators with permission level 2 can also use `/chromabridge on`, `/chromabridge off`, `/chromabridge viewdetails on|off`, `/chromabridge mdchatname on|off`, `/chromabridge itemdump`, and `/chromabridge reload`. `itemdump` prints the held item's extracted details privately to the command sender and the server log.

The Discord-only `!list` command returns the current online player list to Discord; it is not broadcast in Minecraft.

## Item cards and safety

Item cards are extracted from nested chat components, hover text, and item hovers. When no item hover is present, bracket labels can match an exact item name or tooltip line in the sender's main hand, offhand, armor, inventory, Ender Chest, open container, or optional Curios slots on Forge 1.18.2. Attributes are formatted one modifier per line. Vault Hunters and Curios integration is isolated to Forge 1.18.2 and accessed optionally, so neither mod is required; Apotheosis checks are guarded by loader mod-presence APIs and use native item data. Ambiguous matches are not guessed.

Inline cards use rarity-colored embeds titled `<Item Name> • <Rarity>` with Discord's 16-color ANSI tooltip inside the description. Compact cards use the same rarity-colored title and Blurple View Details button; detail text is held in a bounded, expiring cache and shown only in an ephemeral interaction response. Dark gray and dark blue tooltip text and embed accents are remapped to visible gray; dark red is shown as bright red. Other Minecraft formatting colors retain their existing mappings.

The relay disables mass mentions and role mentions, and only resolves individual user mentions when enabled. Outbound sends are sequential, bounded, and rate-limit aware. A disconnect clears queued messages rather than flooding Discord with stale chat after recovery.

## Build and verification

Run the shared tests and all five target builds in order:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew --max-workers=1 build
```

Run the complete headless GameTest matrix after building:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew --max-workers=1 verifyGameTests
```

The root build runs Common's unit tests, packages `common`, and invokes each loader's own Gradle wrapper sequentially. `verifyGameTests` then starts each of the five loader-specific headless GameTest servers in sequence and requires the smoke test to pass.