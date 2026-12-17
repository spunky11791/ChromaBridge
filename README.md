ChromaBridge

A server-side Minecraft-to-Discord chat bridge that stays out of your way. No client mods required, no bloated setup, and no walls of raw NBT text dumping into your Discord when someone links an item.
Messages flow both ways between game chat and Discord, a single pinned message keeps track of who's online, and linked items show up as compact cards with a View details button that matches the in-game tooltip colors. Even if you don't set up a Discord bot at all, /showitem, /showitems, and chat/inventory link shortcuts still work right out of the box in-game.
Team, party, guild, colony, town, proximity, and whisper chats (like FTB Teams, MineColonies, and Towntalk) stay private in Minecraft by default—they won't leak into Discord.

Supported versions


Loader	Minecraft	Notes
Forge
	1.18.2	Server-side only
Forge
	1.20.1	Server-side only
Fabric
	1.20.1	Needs Fabric API
NeoForge
	1.21.1	Server-side only
Fabric
	1.21.1	Needs Fabric API
Fabric
	26.4	Needs Fabric API

Everything runs on the server, so your players can join with a completely vanilla client.

Setup


1. Drop it on your server

1. Grab the ChromaBridge JAR that matches your server's loader and Minecraft version.
2. Put it in your server's mods folder. If you're on Fabric (1.20.1, 1.21.1, or 26.4), make sure Fabric API is in there too.
3. Boot the server once so it generates config/chromabridge.toml.
If you only want in-game hoverable item links and don't care about Discord integration yet, you're already done—leave bot_token and channel_id blank and /showitem / /showitems will still work.

2. Make your Discord bot

1. Head over to the Discord Developer Portal and sign in.
2. Click New Application, name it after your server, and hit Create.
3. Click the Bot tab on the left.
4. Hit Reset Token, confirm, and copy the token somewhere safe for a minute. Treat this like a password and don't share it.
5. Scroll down to Privileged Gateway Intents on that same page and turn on Server Members Intent and Message Content Intent.
6. Hit Save Changes at the bottom.

3. Invite the bot to your Discord

1. Open the OAuth2 tab on the left (and URL Generator if you see it).
2. Under Scopes, check bot.
3. Under Bot Permissions, check:
	• View Channels
	• Send Messages
	• Embed Links
	• Read Message History
	• Manage Messages (needed so the bot can pin and update the online player list)
4. Copy the invite link at the bottom, open it in your browser, pick your Discord server, and click Authorize.
5. Make sure the bot can actually see and post in the channel you're linking (especially if it's a private channel).

4. Grab your channel ID

1. In Discord, open User Settings (the gear icon next to your name).
2. Go to Advanced and flip on Developer Mode.
3. Right-click the text channel you want linked to Minecraft and click Copy Channel ID.

5. Hook them together

1. Open config/chromabridge.toml on your server.
2. Paste your bot token into bot_token and your channel ID into channel_id, keeping the quotes around both. (You don't need a Guild ID—ChromaBridge finds your server automatically.)
3. Save the file and run /chromabridge reload in-game or in the server console. It'll connect right away without needing a restart.
Optional extras:
• Player heads & names on Discord chat: Create a webhook in that channel (Integrations → Webhooks → New Webhook → Copy Webhook URL) and paste it into webhook_url.
• Custom private chat filters: Standard party, colony, town, and whisper chats are already blocked by default. If you run a plugin or mod with its own chat tag (like [Squad]), add it to ignored_chat_prefixes in config/chromabridge.toml.

Commands


Everyone

• /showitem — Links whatever you're holding (or your off-hand if your main hand is empty) in chat and posts a matching item card to Discord. Chat shortcuts ([item], [hand], [offhand], [helmet], [chestplate], [leggings], [boots], [curios], [trinkets]) and inventory link hotkeys (like Quark or Apotheosis) work the same way.
• /showitems — Opens a 9-slot chest window where you can drop up to 9 items and share them all at once.
• /discord — Shows your server's Discord invite link in-game if you've set invite_url in the config. Doesn't post anything to Discord.
• /chromabridge — Lists available commands in-game.
• /chromabridge status — Shows whether Discord is connected and how many players are online.

Server staff

• /chromabridge on and /chromabridge off — Turns the Discord bridge on or off without touching normal in-game chat or item links.
• /chromabridge itemsharing on and /chromabridge itemsharing off — Toggles item card sharing on or off while keeping regular chat flowing.
• /chromabridge namebrackets on and /chromabridge namebrackets off — Switches Discord player names between [Player] and Player:.
• /chromabridge servermessages on and /chromabridge servermessages off — Toggles whether /say server announcements get forwarded to Discord.
• /chromabridge itemdump and /chromabridge itemdump raw — Dumps the held item's tooltip or full raw data to logs/ for troubleshooting without posting to Discord.
• /chromabridge reload — Reloads chromabridge.toml, reconnects if your token or channel changed, and refreshes the pinned player list.

Tested on & Mod Compatibility

ChromaBridge has been live-tested across Vanilla Minecraft (1.18.2, 1.20.1, 1.21.1, and 26.4 on Forge, NeoForge, and Fabric) as well as five major modpacks:
• Vault Hunters 3rd Edition Remastered 4.0.3 (Forge 1.18.2)
• Better MC [FORGE] BMC4 (Forge 1.20.1)
• All the Mods 10 (ATM10) (NeoForge 1.21.1)
• Better MC [NEOFORGE] BMC5 (NeoForge 1.21.1)
• Prominence II: Hasturian Era (Fabric 1.20.1)

Dedicated 1:1 Mod Support (35+ Mods)

In addition to universal server-safe fallback support for any mod using standard DataComponents, NBT, or hover text, ChromaBridge includes bespoke 1:1 tooltip, attribute, rarity, socket/gem, energy, and Shift/Alt dropdown formatting for:
• RPG, Gear & Progression: Vault Hunters (the_vault), Apotheosis (apothic_attributes / apothic_enchanting), Zenith & Zenith Attributes (zenith_renewed), Tierify / Tiered, Silent Gear, Simply Swords, Spell Engine & RPG Series (Wizards, Paladins & Priests, Archers, Jewelry), Better Combat, Reach Entity Attributes, Artifacts, Curios, and Trinkets.
• Magic, Dimensions & Bosses: L_Ender's Cataclysm, The Aether, Mowzie's Mobs, The Twilight Forest, Alex's Caves, Ars Nouveau, Iron's Spells 'n Spellbooks, Botania, BetterEnd, BetterNether, and Prominent.
• Tech, Storage & Utilities: Applied Energistics 2 (AE2), Mekanism, Create, Sophisticated Backpacks & Storage, Advanced Netherite, and Waystones.
