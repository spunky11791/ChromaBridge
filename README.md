# ChromaBridge

Welcome to an easier way to keep your Minecraft server and Discord together. Players see live chat move both ways between the game and Discord, a pinned list of who's online that updates automatically, and rich item cards in Discord when someone shares an item. ChromaBridge runs on the server, so everyone can join with a completely vanilla client.

## Supported versions

| Loader | Minecraft |
| --- | --- |
| Forge | 1.18.2 |
| Forge | 1.20.1 |
| Fabric | 1.20.1 |
| NeoForge | 1.21.1 |
| Fabric | 1.21.1 |

ChromaBridge works completely with vanilla clients on every supported version: Minecraft 1.18.2 and 1.20.1 on Forge, Minecraft 1.20.1 and 1.21.1 on Fabric, and Minecraft 1.21.1 on NeoForge. Players need zero client mods.

## Get started

1. Put the matching ChromaBridge jar in your server's `mods/` folder. On Fabric, add Fabric API too.
2. Create and invite a Discord bot. Give it access to the channel and turn on Message Content and Server Members in the bot settings. For the pinned player list, also allow it to manage messages.
3. In Discord, turn on Developer Mode in Advanced settings, then right-click your text channel and choose Copy Channel ID. Start the server once to create `config/chromabridge.toml`, then paste in your bot token and channel ID. Keep the bot token private.
4. Start the server again, or run `/chromabridge reload` to connect without restarting.

## Commands

### Player commands

- `/showitem`: players share the item in their main hand as a hoverable link in Minecraft chat and a matching item card in Discord. Inventory chat-link hotkeys can share items the same way.
- `/discord`: players see the configured invite link in Minecraft when `invite_url` is set and `enable_discord_command = true`. It does not post a message to Discord.

### Operator & admin commands

The commands below that require permission level 2 are for server operators and the server console. `/chromabridge`, `/chromabridge shareitem`, and `/chromabridge status` are also available to regular players.

- `/chromabridge`: shows command help in Minecraft; it does not send anything to Discord.
- `/chromabridge shareitem`: shares the item in your main hand as a hoverable link in Minecraft chat and a matching item card in Discord.
- `/chromabridge status`: shows the relay connection and online-player status in Minecraft; it does not send a Discord message.
- `/chromabridge on` (permission level 2): turns ChromaBridge messages between Minecraft and Discord on and confirms the change in Minecraft.
- `/chromabridge off` (permission level 2): pauses ChromaBridge messages between Minecraft and Discord and confirms the change in Minecraft.
- `/chromabridge shareitems on` or `/chromabridge shareitems off` (permission level 2): enables or disables item cards sent to Discord through item links, and confirms the change in Minecraft. Regular chat relay remains on.
- `/chromabridge viewdetails on` or `/chromabridge viewdetails off` (permission level 2): chooses whether Discord item cards use a private details button or show full details in the message, and confirms the choice in Minecraft.
- `/chromabridge mdchatname on` or `/chromabridge mdchatname off` (permission level 2): changes how Minecraft player names are shown in relayed Discord chat, and confirms the choice in Minecraft.
- `/chromabridge itemdump` (permission level 2): prints details about the item in your main hand privately in Minecraft and in the server log; it does not send an item card to Discord.
- `/chromabridge reload` (permission level 2): reloads `config/chromabridge.toml`, reconnects to Discord if connection settings changed, and immediately refreshes the pinned online-player list in Discord when pinned status is enabled. The result is confirmed in Minecraft.

---

## Tested & Verified

- **Vanilla Minecraft:** Tested on all supported vanilla versions (`1.18.2`, `1.20.1`, and `1.21.1` across Forge, Fabric, and NeoForge).
- **Modpacks:** Tested on **Vault Hunters Third Edition Remastered 4.0.3**, **ATM10 8.7**, and **BMC4**.
