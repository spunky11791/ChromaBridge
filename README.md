# ChromaBridge

Keep your Minecraft server and Discord connected without asking anyone to install mods. Messages flow both ways between game chat and Discord, a pinned list in Discord keeps track of who's online, and players can share items right into chat so Discord gets a clean, readable item card to match. Even if you leave Discord unconfigured, in-game item sharing and local commands still work right out of the box.

## Supported versions

| Loader | Minecraft |
| --- | --- |
| Forge | 1.18.2 |
| Forge | 1.20.1 |
| Fabric | 1.20.1 |
| NeoForge | 1.21.1 |
| Fabric | 1.21.1 |

ChromaBridge runs on the server only, so players can join with a normal, unmodded Minecraft client on any version listed above.

## Setup

### 1. Install ChromaBridge on your server

1. Download the ChromaBridge file that matches your server's loader and Minecraft version.
2. Drop it into your server's `mods` folder. If you run Fabric, add Fabric API too.
3. Start the server once so ChromaBridge creates its settings file at `config/chromabridge.toml`.

If you only want in-game hoverable item links and don't plan to connect Discord yet, you can stop right here—leave `bot_token` and `channel_id` blank and players can still use `/showitem` and `/showitems` in chat.

### 2. Create your Discord bot

1. Open the Discord Developer Portal in your browser and sign in.
2. Click **New Application**, give it a name (like your server's name), and click **Create**.
3. Open the **Bot** tab on the left.
4. Click **Reset Token**, confirm, and copy the token somewhere safe for a minute. Treat this like a password and never share it publicly.
5. Scroll down to **Privileged Gateway Intents** on the same page and turn on **Server Members Intent** and **Message Content Intent**.
6. Click **Save Changes** at the bottom of the page.

### 3. Invite the bot to your Discord server

1. Open the **OAuth2** tab on the left (and **URL Generator** if shown).
2. Under **Scopes**, check **bot**.
3. Under **Bot Permissions**, check:
   - **View Channels**
   - **Send Messages**
   - **Embed Links**
   - **Read Message History**
   - **Manage Messages** (needed for the pinned online player list)
4. Copy the generated link at the bottom, open it in your browser, pick your Discord server, and click **Authorize**.
5. Make sure the bot also has access to the specific text channel you want to link (especially if that channel is private).

### 4. Copy your channel ID

1. In Discord, open **User Settings** (the gear icon near your name).
2. Go to **Advanced** and turn on **Developer Mode**.
3. Right-click the text channel you want Minecraft chat connected to and choose **Copy Channel ID**.

### 5. Connect Minecraft and Discord

1. Open `config/chromabridge.toml` on your server.
2. Paste your bot token into `bot_token` and your channel ID into `channel_id`, keeping the quotes around both values.
3. Save the file, then restart the server or run `/chromabridge reload` in-game or in the server console.

Optional: if you want Discord chat to show each player's Minecraft name and face, create a webhook in that channel's settings (**Integrations** → **Webhooks** → **New Webhook** → **Copy Webhook URL**) and paste it into `webhook_url`.

## Commands

### For everyone

- `/showitem` — Shares the item in your main hand (or off-hand if your main hand is empty) as a hoverable link in Minecraft chat and posts a matching item card in Discord when connected. Inventory link shortcuts work the same way.
- `/showitems` — Opens a chest window where you can pick several items and share them together.
- `/discord` — Shows your server's Discord invite link in Minecraft when you have one set up. It doesn't post anything to Discord.
- `/chromabridge` — Shows the command list in Minecraft without posting to Discord.
- `/chromabridge status` — Shows whether Discord is connected and how many players are online. It doesn't post to Discord.

### For server staff

- `/chromabridge on` and `/chromabridge off` — Turns messages between Minecraft and Discord on or off. Normal game chat and in-game item links keep working either way.
- `/chromabridge itemsharing on` and `/chromabridge itemsharing off` — Turns item sharing on or off while keeping regular chat connected.
- `/chromabridge namebrackets on` and `/chromabridge namebrackets off` — Changes how Minecraft player names look in Discord chat.
- `/chromabridge servermessages on` and `/chromabridge servermessages off` — Turns forwarding of `/say` server announcements to Discord on or off.
- `/chromabridge itemdump` — Prints details about the item in your hand to you and the server console for troubleshooting, without posting to Discord.
- `/chromabridge reload` — Reloads your settings, reconnects if your Discord info changed, and refreshes the pinned online player list.

## What it works with

- **Vanilla Minecraft:** Tested across `1.18.2`, `1.20.1`, and `1.21.1` on Forge, Fabric, and NeoForge.
- **Modpacks:** Tested on **Vault Hunters Third Edition Remastered 4.0.3**, **ATM10 8.7**, and **BMC4**, including custom gear, rarities, stored energy, and mod tooltips.
