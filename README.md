# ChromaBridge

A server-side Minecraft-to-Discord chat bridge designed to stay out of your way. No client mods required, simple configuration, and clean Discord item cards instead of raw NBT dumps.

Messages flow both ways between Minecraft chat and Discord, a single pinned message tracks online players, and linked items appear as compact embeds with a **View details** button that matches in-game tooltip colors. Even without a Discord bot configured, `/showitem`, `/showitems`, and chat/inventory item links work out of the box in-game.

Team, party, guild, colony, town, proximity, and whisper chats (such as FTB Teams, MineColonies, and Towntalk) stay private in Minecraft by default and are never forwarded to Discord.

> **Modded Compatibility Note:** Because Minecraft mods render custom tooltips and item data in many different ways (often on the client side only), there may still be occasional edge cases where a specific item's custom tooltip, rarity, or stat block doesn't show up yet—or simply wasn't encountered during testing. If you run into an item that doesn't render as expected, feel free to leave a comment, open an issue or feature request, or submit a pull request, and I'll look into adding support when I have time!


Contributing

Contributions, bug reports, and new mod compatibility pull requests are welcome! If you'd like to add support for another mod or modpack—including with AI coding assistants—check out AGENTS.md and CONTRIBUTING.md in the repository for project layout, loader isolation, and server-safety guidelines.

## Supported Versions

| Loader | Minecraft | Notes |
| --- | --- | --- |
| Forge | `1.18.2` | Server-side only |
| Forge | `1.20.1` | Server-side only |
| Fabric | `1.20.1` | Requires Fabric API |
| NeoForge | `1.21.1` | Server-side only |
| Fabric | `1.21.1` | Requires Fabric API |
| Fabric | `26.4` | Requires Fabric API |

Everything runs on the server; players can join with a standard vanilla client.

## Setup

### 1. Install on your server

1. Download the ChromaBridge JAR matching your server's loader and Minecraft version.
2. Place it in your server's `mods/` folder. On Fabric servers, make sure Fabric API is installed as well.
3. Start the server once to generate `config/chromabridge.toml`.

If you only want in-game hoverable item links without Discord integration, leave `bot_token` and `channel_id` blank. `/showitem` and `/showitems` still work normally.

### 2. Create a Discord bot

1. Open the [Discord Developer Portal](https://discord.com/developers/applications) and sign in.
2. Click **New Application**, give it a name, and click **Create**.
3. Open the **Bot** tab on the left.
4. Click **Reset Token**, confirm, and copy the token. Treat it like a password and never commit or share it.
5. Under **Privileged Gateway Intents**, enable **Server Members Intent** and **Message Content Intent**.
6. Click **Save Changes**.

### 3. Invite the bot to your server

1. Open **OAuth2** → **URL Generator**.
2. Under **Scopes**, check `bot`.
3. Under **Bot Permissions**, check:
   - View Channels
   - Send Messages
   - Embed Links
   - Read Message History
   - Manage Messages *(used to pin and update the online player list)*
4. Open the generated URL in your browser, select your Discord server, and click **Authorize**.
5. Confirm the bot has permission to view and post in your target channel (especially for private channels).

### 4. Copy your channel ID

1. In Discord, open **User Settings** → **Advanced** and enable **Developer Mode**.
2. Right-click the text channel you want to bridge and click **Copy Channel ID**.

### 5. Configure and reload

1. Open `config/chromabridge.toml` on your server.
2. Paste your token into `bot_token` and your channel ID into `channel_id`, keeping the quotes around both. (No guild ID is needed—ChromaBridge detects the server from the channel.)
3. Save the file and run `/chromabridge reload` in-game or from the server console to connect immediately without restarting.

**Optional settings:**
- **Player avatars & display names:** Create a channel webhook (**Integrations → Webhooks → New Webhook → Copy Webhook URL**) and paste it into `webhook_url`.
- **Custom private chat filters:** Common party, team, colony, town, and whisper channels are blocked by default. To ignore additional channel tags (such as `[Squad]`), add them to `ignored_chat_prefixes` in `config/chromabridge.toml`.

## Commands

### Everyone
- `/showitem` — Links your held item (or off-hand item if your main hand is empty) in chat and posts a matching item card to Discord.
- `/showitems` — Opens a 9-slot chest picker where you can share up to 9 items at once.
- `/discord` — Displays your server's `invite_url` in-game without posting to Discord.
- `/chromabridge` — Lists available commands.
- `/chromabridge status` — Shows Discord connection status and current player counts.

### Server Staff
- `/chromabridge on` / `/chromabridge off` — Toggles the Discord bridge without affecting normal in-game chat or item links.
- `/chromabridge itemsharing on` / `/chromabridge itemsharing off` — Toggles Discord item cards while keeping chat relay active.
- `/chromabridge namebrackets on` / `/chromabridge namebrackets off` — Switches relayed Discord names between `<Player>` and `Player:`.
- `/chromabridge servermessages on` / `/chromabridge servermessages off` — Toggles forwarding `/say` server announcements to Discord.
- `/chromabridge itemdump` / `/chromabridge itemdump raw` — Dumps the held item's tooltip or full raw NBT/component payload to `logs/` for debugging without posting to Discord.
- `/chromabridge reload` — Reloads `chromabridge.toml`, reconnects if credentials changed, and refreshes the pinned player list.

## Tested Modpacks & Mod Compatibility

ChromaBridge has been live-tested on Vanilla Minecraft (`1.18.2`, `1.20.1`, `1.21.1`, `26.4`) and seven major modpacks:

- **Vault Hunters 3rd Edition Remastered** (`Forge 1.18.2`)
- **DawnCraft – Echoes of Legends** (`Forge 1.18.2`)
- **Better MC [FORGE] BMC4** (`Forge 1.20.1`)
- **DeceasedCraft – Urban Zombie Apocalypse** (`Forge 1.20.1`)
- **Prominence II: Hasturian Era** (`Fabric 1.20.1`)
- **All the Mods 10 (ATM10)** (`NeoForge 1.21.1`)
- **Better MC [NEOFORGE] BMC5** (`NeoForge 1.21.1`)

### Built-in Mod Support

Alongside universal server-safe fallback formatting for standard `DataComponents`, NBT, and hover text, ChromaBridge includes dedicated tooltip, attribute, rarity, socket/gem, energy, and Shift-expanded stat extractors for:

- **RPG, Gear & Combat:** Vault Hunters (`the_vault`), Apotheosis / Apothic Attributes, Zenith & Zenith Attributes, Epic Fight, Tierify / Tiered, Silent Gear, Simply Swords, Spell Engine & RPG Series (Wizards, Paladins & Priests, Archers, Jewelry), Better Combat, Shield Expansion, Reach Entity Attributes, Artifacts, Curios, Trinkets, Nameless Trinkets, Armor Set Bonuses (`spacecatasb`), Obscure API, Enchant Limiter, Majrusz's Library, Clean Tooltips, and Durability Tooltip.
- **Firearms & Survival:** Timeless and Classics Zero (TaCZ + gun packs, `gundb`, `tacz_eo`, `tacztweaks`), LesRaisins Tactical (`lrtactical`), Legendary Survival Overhaul, Protection Pixel, Spore, The Hordes, Item Scrapper, and Hazardous.
- **Magic, Dimensions & Bosses:** L_Ender's Cataclysm, The Aether, Blue Skies, Mowzie's Mobs, The Twilight Forest, Alex's Caves, Ars Nouveau, Iron's Spells 'n Spellbooks, Botania, Hexerei, BetterEnd, BetterNether, and Prominent.
- **Tech, Storage & Utilities:** Applied Energistics 2 (AE2), Mekanism, Create, Refined Storage, Powah, Modular Routers, Sophisticated Backpacks & Storage, Advanced Netherite, and Waystones.
