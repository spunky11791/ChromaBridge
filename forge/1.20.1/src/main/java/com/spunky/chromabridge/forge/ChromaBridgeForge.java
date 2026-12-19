package com.spunky.chromabridge.forge;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.spunky.chromabridge.BridgeConfig;
import com.spunky.chromabridge.BridgeConfigStore;
import com.spunky.chromabridge.BridgeRuntime;
import com.spunky.chromabridge.ItemCard;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

@Mod("chromabridge")
public final class ChromaBridgeForge {
    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final int PICKER_ROWS = 3;
    private static final int PICKER_SLOTS = PICKER_ROWS * 9;
    private static final int PREVIEW_START = 9;
    private static final int MAX_SHARED_ITEMS = 9;
    private static final int CLEAR_SLOT = 0;
    private static final int INFO_SLOT = 4;
    private static final int SHARE_SLOT = 8;
    private static final long ITEM_CARD_DEDUPE_NANOS = 2_000_000_000L;
    private static final Map<String, Long> RECENT_ITEM_CARDS = new HashMap<>();
    private final BridgeConfigStore configStore = new BridgeConfigStore(
        FMLPaths.CONFIGDIR.get().resolve("chromabridge.toml")
    );
    private final BridgeRuntime runtime = new BridgeRuntime(configStore, this::onDiscordMessage, this::onConnectionChanged);
    private volatile MinecraftServer server;
    private final java.util.concurrent.atomic.AtomicInteger unmatchedLogs = new java.util.concurrent.atomic.AtomicInteger();
    private static volatile ChromaBridgeForge instance;

    public ChromaBridgeForge() {
        try {
            runtime.reload();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load ChromaBridge configuration", exception);
        }
        MinecraftForge.EVENT_BUS.addListener(this::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, this::onServerChat);
        MinecraftForge.EVENT_BUS.addListener(this::onCommand);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(this::onLivingDeath);
        MinecraftForge.EVENT_BUS.addListener(this::onAdvancement);
        LOGGER.log(System.Logger.Level.INFO, "ChromaBridge initialized for Forge 1.20.1 (native item-card extraction)");
        instance = this;
    }

    private void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        server = event.getServer();
        try {
            runtime.reload();
            updatePlayerStatus();
            runtime.serverStarted();
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "Could not reload ChromaBridge configuration", exception);
        }
    }

    private void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        runtime.serverStopping();
    }

    private void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        server = null;
        runtime.close();
    }

    private void onPlayerLoggedIn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (runtime.config().showJoinLeaveMessages()) {
                sendEvent(player, "join", player.getGameProfile().getName());
            }
            updatePlayerStatus();
        }
    }

    private void onPlayerLoggedOut(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            if (runtime.config().showJoinLeaveMessages()) {
                sendEvent(player, "leave", player.getGameProfile().getName());
            }
            updatePlayerStatus(player.getUUID());
        }
    }

    private void onLivingDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && runtime.config().showDeathMessages()) {
            sendEvent(player, "death", player.getGameProfile().getName(), "died");
        }
    }

    private void onAdvancement(net.minecraftforge.event.entity.player.AdvancementEvent.AdvancementEarnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !runtime.config().showAdvancements()) {
            return;
        }
        String title = NativeChat.announcedTitle(event.getAdvancement().getDisplay());
        if (!title.isBlank()) {
            sendEvent(player, "advancement", player.getGameProfile().getName(), title);
        }
    }

    private void sendEvent(Object player, String key, Object... arguments) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        String fallback = runtime.config().defaultLanguage();
        String language = NativeChat.locale(serverPlayer, fallback);
        int color = switch (key) {
            case "join" -> 0x57F287;
            case "leave" -> 0xED4245;
            case "death" -> 0xED4245;
            default -> 0xFEE75C;
        };
        runtime.sendPlayerEvent(serverPlayer.getGameProfile().getName(), serverPlayer.getUUID(), key,
            com.spunky.chromabridge.BridgeTranslations.text(language, language, key, arguments), color);
    }

    private void updatePlayerStatus() {
        updatePlayerStatus(null);
    }

    private void updatePlayerStatus(java.util.UUID excludedPlayerId) {
        MinecraftServer current = server;
        if (current != null) {
            runtime.updatePlayerStatus(current.getPlayerList().getPlayers().stream()
                .filter(player -> excludedPlayerId == null || !player.getUUID().equals(excludedPlayerId))
                .map(ServerPlayer::getGameProfile).map(profile -> profile.getName()).toList(),
                current.getPlayerList().getMaxPlayers());
        }
    }

    private void onServerChat(ServerChatEvent event) {
        if (event.isCanceled() || FtbTeamsChat.isPlayerChatRedirected(event.getPlayer())) {
            return;
        }
        String chatKey = event.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc ? tc.getKey() : null;
        if (!com.spunky.chromabridge.PublicChatFilter.isPublicChat(chatKey, event.getMessage().getString(), event.getRawText(), runtime.config().ignoredChatPrefixes())) {
            return;
        }
        if (runtime.config().enabled()) {
            ServerPlayer player = event.getPlayer();
            String content = event.getMessage().getString();
            boolean itemSharing = runtime.config().enableItemSharing();
            List<com.spunky.chromabridge.ItemCard> cards = itemSharing
                ? NativeChat.cards(event.getMessage(), content, player) : List.of();
            boolean unmatched = itemSharing && cards.isEmpty() && NativeChat.hasLabel(event.getMessage(), content);
            if (itemSharing && (runtime.config().debugItemCards() || (unmatched && unmatchedLogs.getAndIncrement() < 5))) {
                LOGGER.log(System.Logger.Level.INFO, "Item-card {0}: {1}, cards={2}",
                    unmatched ? "unmatched label" : "debug",
                    NativeChat.describe(event.getMessage(), content, player),
                    cards.stream().map(com.spunky.chromabridge.ItemCard::title).toList());
            }
            List<com.spunky.chromabridge.ItemCard> cardsToSend = cards.stream()
                .filter(card -> !wasRecentlyPublished(player.getUUID(), card)).toList();
            if (runtime.sendPlayerMessage(NativeChat.displayName(player), player.getGameProfile().getName(),
                player.getUUID(), content, cardsToSend)) {
                cardsToSend.forEach(card -> rememberPublishedCard(player.getUUID(), card));
            }
        }
    }

    private void onCommand(CommandEvent event) {
        if (event.isCanceled() || !runtime.config().enabled() || !runtime.config().showServerMessages()) {
            return;
        }
        var parsed = event.getParseResults();
        if (!parsed.getExceptions().isEmpty() || parsed.getContext().getNodes().isEmpty()
            || !"say".equals(parsed.getContext().getNodes().get(0).getNode().getName())
            || !"Server".equals(parsed.getContext().getSource().getDisplayName().getString())) {
            return;
        }
        String input = parsed.getReader().getString();
        if (input.startsWith("/")) {
            input = input.substring(1);
        }
        if (input.startsWith("say ")) {
            String message = parsed.getContext().build(input).getArgument("message", MessageArgument.Message.class).getText();
            runtime.sendPlayerMessage("Server", "Server", new UUID(0L, 0L), message, List.of());
        }
    }

    private void onConnectionChanged(boolean connected) {
        if (!runtime.config().announceConnectionStatus()) {
            return;
        }
        String message = "[ChromaBridge] Discord relay " + (connected ? "reconnected" : "disconnected");
        LOGGER.log(System.Logger.Level.INFO, message);
        MinecraftServer current = server;
        if (current != null) {
            current.execute(() -> {
                if (server == current && runtime.config().announceConnectionStatus()) {
                    current.getPlayerList().getPlayers().stream().filter(player -> player.hasPermissions(2))
                        .forEach(player -> player.sendSystemMessage(Component.literal(message)));
                }
            });
        }
    }

    private void onDiscordMessage(com.spunky.chromabridge.DiscordRelay.InboundMessage message) {
        MinecraftServer current = server;
        if (current == null) {
            return;
        }
        current.execute(() -> {
            if (message.content().strip().equalsIgnoreCase("!list")) {
                String names = current.getPlayerList().getPlayers().stream()
                    .map(ServerPlayer::getGameProfile).map(profile -> profile.getName())
                    .sorted(String.CASE_INSENSITIVE_ORDER).collect(java.util.stream.Collectors.joining(", "));
                String language = runtime.config().defaultLanguage();
                runtime.sendServerMessage(names.isBlank()
                    ? com.spunky.chromabridge.BridgeTranslations.text(language, language, "players_empty")
                    : com.spunky.chromabridge.BridgeTranslations.text(language, language, "players_online", names));
                return;
            }
            MutableComponent prefix = Component.literal("[Discord] ").withStyle(style -> style.withColor(0x5865F2));
            Component author = Component.literal(message.author()).withStyle(style -> style.withColor(0xFFFFFF));
            MutableComponent rendered = prefix.append(author)
                .append(Component.literal(": ").withStyle(style -> style.withColor(0xFFFFFF)));
            for (com.spunky.chromabridge.DiscordText.Segment segment : message.segments()) {
                MutableComponent part = Component.literal(segment.text()).withStyle(style -> style.withColor(0xFFFFFF));
                if (segment.hasEmojiHover()) {
                    part = part.withStyle(style -> style.withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                        net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                        Component.literal("Emoji: " + segment.emojiName()))));
                }
                rendered.append(part);
            }
            current.getPlayerList().broadcastSystemMessage(rendered, false);
        });
    }

    private void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("discord")
            .requires(source -> runtime.config().enableDiscordCommand())
            .executes(context -> showDiscord(context.getSource())));
        event.getDispatcher().register(Commands.literal("showitem")
            .requires(source -> runtime.config().enableShowItemCommand())
            .executes(context -> shareHeldItem(context.getSource())));
        event.getDispatcher().register(Commands.literal("showitems")
            .requires(source -> runtime.config().enableShowItemCommand())
            .executes(context -> openItemPicker(context.getSource())));
        event.getDispatcher().register(Commands.literal("chromabridge")
            .requires(source -> true)
            .executes(context -> showHelp(context.getSource()))
            .then(Commands.literal("help").executes(context -> showHelp(context.getSource())))
            .then(Commands.literal("status").executes(context -> showStatus(context.getSource())))
            .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                .executes(context -> setEnabled(context.getSource(), true)))
            .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                .executes(context -> setEnabled(context.getSource(), false)))
            .then(Commands.literal("itemsharing").requires(source -> source.hasPermission(2))
                .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                    .executes(context -> setItemSharing(context.getSource(), true)))
                .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                    .executes(context -> setItemSharing(context.getSource(), false))))
            .then(Commands.literal("servermessages").requires(source -> source.hasPermission(2))
                .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                    .executes(context -> setServerMessages(context.getSource(), true)))
                .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                    .executes(context -> setServerMessages(context.getSource(), false))))
            .then(Commands.literal("namebrackets").requires(source -> source.hasPermission(2))
                .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                    .executes(context -> setAngleNames(context.getSource(), true)))
                .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                    .executes(context -> setAngleNames(context.getSource(), false))))
            .then(Commands.literal("itemdump").requires(source -> source.hasPermission(2))
                .executes(context -> dumpHeldItem(context.getSource()))
                .then(Commands.literal("raw").executes(context -> dumpHeldItemRaw(context.getSource()))))
            .then(Commands.literal("reload").requires(source -> source.hasPermission(2))
                .executes(context -> reload(context.getSource()))));
    }

    private int showHelp(CommandSourceStack source) {
        MutableComponent help = Component.literal("[ChromaBridge]").withStyle(ChatFormatting.AQUA);
        if (runtime.config().enableDiscordCommand()) {
            appendHelpLine(help, "/discord", "Discord invite link");
        }
        if (runtime.config().enableShowItemCommand()) {
            appendHelpLine(help, "/showitem", "Share held item");
            appendHelpLine(help, "/showitems", "Opens a window to share multiple items");
        }
        appendHelpLine(help, "/chromabridge status", "Relay & config status");
        if (source.hasPermission(2)) {
            appendHelpLine(help, "/chromabridge on|off", "Toggle relay");
            appendHelpLine(help, "/chromabridge itemsharing on|off", "Toggle item sharing");
            appendHelpLine(help, "/chromabridge servermessages on|off", "Toggle /say relay");
            appendHelpLine(help, "/chromabridge namebrackets on|off", "Toggle name brackets");
            appendHelpLine(help, "/chromabridge itemdump", "Inspect held item data");
            appendHelpLine(help, "/chromabridge reload", "Reload configuration");
        }
        sendFeedback(source, help);
        return 1;
    }

    private static void sendFeedback(CommandSourceStack source, Component message) {
        if (source.getEntity() instanceof ServerPlayer player) {
            player.sendSystemMessage(message);
        } else {
            source.sendSuccess(() -> message, false);
        }
    }

    private static void appendHelpLine(MutableComponent message, String command, String description) {
        message.append(Component.literal("\n" + command).withStyle(ChatFormatting.WHITE));
        message.append(Component.literal(" - " + description).withStyle(ChatFormatting.AQUA));
    }

    private int showStatus(CommandSourceStack source) {
        BridgeConfig config = runtime.config();
        BridgeRuntime.StatusSnapshot status = runtime.statusSnapshot();
        sendFeedback(source, statusMessage(config, status));
        return 1;
    }

    static MutableComponent statusMessage(BridgeConfig config, BridgeRuntime.StatusSnapshot status) {
        MutableComponent message = Component.literal("[ChromaBridge] ").withStyle(ChatFormatting.AQUA);
        appendStatusLine(message, "Relay: ", status.relayEnabled() ? "Enabled" : "Disabled",
            status.relayEnabled() ? ChatFormatting.GREEN : ChatFormatting.RED);
        appendStatusLine(message, "Connection: ", status.connected() ? "Connected" : "Disconnected",
            status.connected() ? ChatFormatting.GREEN : ChatFormatting.RED);
        appendStatusLine(message, "Discord: ",
            status.guildName() == null || status.guildName().isBlank() ? "Unavailable" : status.guildName(),
            ChatFormatting.WHITE);
        if (status.guildName() != null && !status.guildName().isBlank()) {
            message.append(Component.literal(" (#" + availableName(status.channelName()) + ")")
                .withStyle(ChatFormatting.AQUA));
        }
        appendStatusLine(message, "Gateway Latency: ", latencyText(status.gatewayPing()), latencyColor(status.gatewayPing()));
        appendStatusLine(message, "Online [", status.onlinePlayers() + "/" + status.maxPlayers() + "]",
            ChatFormatting.WHITE);
        appendToggleLine(message, "Item Sharing: ", config.enableItemSharing());
        appendToggleLine(message, "Name Brackets: ", config.useAngleBracketChatNames());
        appendToggleLine(message, "Pinned Status: ", config.enablePinnedStatus());
        return message;
    }

    private static void appendStatusLine(MutableComponent message, String label, String value, ChatFormatting color) {
        message.append(Component.literal("\n" + label).withStyle(ChatFormatting.WHITE));
        message.append(Component.literal(value).withStyle(color));
    }

    private static void appendToggleLine(MutableComponent message, String label, boolean enabled) {
        appendStatusLine(message, label, enabled ? "ON" : "OFF",
            enabled ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    private static String latencyText(long gatewayPing) {
        return gatewayPing < 0 ? "Unavailable" : gatewayPing + "ms";
    }

    static ChatFormatting latencyColor(long gatewayPing) {
        if (gatewayPing < 0 || gatewayPing > 250) {
            return ChatFormatting.RED;
        }
        return gatewayPing < 100 ? ChatFormatting.GREEN : ChatFormatting.YELLOW;
    }

    private static String availableName(String value) {
        return value == null || value.isBlank() ? "Unavailable" : value;
    }

    private int showDiscord(CommandSourceStack source) {
        if (!runtime.config().enableDiscordCommand()) {
            source.sendFailure(bridgeMessage("The /discord command is disabled by the server owner."));
            return 0;
        }
        String invite = runtime.config().inviteUrl();
        if (invite == null || invite.isBlank()) {
            source.sendFailure(bridgeMessage("No Discord invite URL is configured."));
            return 0;
        }
        try {
            if (!"https".equalsIgnoreCase(java.net.URI.create(invite).getScheme())) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException exception) {
            source.sendFailure(bridgeMessage("The configured Discord invite URL is invalid."));
            return 0;
        }
        sendFeedback(source, bridgeMessage("Join the Discord server")
            .withStyle(style -> style.withColor(0x55FFFF).withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                    net.minecraft.network.chat.ClickEvent.Action.OPEN_URL, invite.trim()))));
        return 1;
    }

    private int setEnabled(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setEnabled(enabled);
            sendFeedback(source, bridgeMessage("Relay " + (enabled ? "enabled" : "disabled") + "."));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int setItemSharing(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setItemSharing(enabled);
            sendFeedback(source, bridgeMessage("Item sharing " + (enabled ? "enabled." : "disabled.")));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int setServerMessages(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setShowServerMessages(enabled);
            sendFeedback(source, bridgeMessage("Server messages " + (enabled ? "enabled." : "disabled.")));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int setAngleNames(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setAngleBracketChatNames(enabled);
            sendFeedback(source, bridgeMessage("Angle-bracket chat names "
                + (enabled ? "enabled." : "disabled.")));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int dumpHeldItemRaw(CommandSourceStack source) {
        return dumpHeldItem(source, true);
    }

    private int dumpHeldItem(CommandSourceStack source) {
        return dumpHeldItem(source, false);
    }

    private int dumpHeldItem(CommandSourceStack source, boolean raw) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            net.minecraft.world.item.ItemStack held = player.getMainHandItem();
            if (held.isEmpty()) {
                source.sendFailure(Component.literal("Hold the item to inspect in your main hand."));
                return 0;
            }
            for (String line : raw ? NativeChat.dumpRaw(held, player) : NativeChat.dump(held, player)) {
                sendFeedback(source, Component.literal(line));
                if (raw) {
                LOGGER.log(System.Logger.Level.INFO, "itemdump raw:\n{0}", NativeChat.dumpRawFull(held));
            } else {
                LOGGER.log(System.Logger.Level.INFO, "itemdump: {0}", line);
            }
            }
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(Component.literal("Only players can use this command."));
            return 0;
        }
    }

    private int reload(CommandSourceStack source) {
        try {
            BridgeConfig config = runtime.reload();
            updatePlayerStatus();
            sendFeedback(source, bridgeMessage("Configuration reloaded; relay "
                + (config.enabled() ? "enabled." : "disabled.")));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int openItemPicker(CommandSourceStack source) {
        if (!runtime.config().enableItemSharing()) {
            source.sendFailure(bridgeMessage("Discord item sharing is currently disabled."));
            return 0;
        }
        try {
            ServerPlayer player = source.getPlayerOrException();
            SimpleContainer display = new SimpleContainer(PICKER_SLOTS);
            List<Integer> selectedPlayerSlots = new ArrayList<>();
            Runnable refresh = () -> {
                for (int slot = 0; slot < PICKER_SLOTS; slot++) {
                    display.setItem(slot, ItemStack.EMPTY);
                }
                display.setItem(CLEAR_SLOT, namedControl(Items.BARRIER, "Clear Selection", ChatFormatting.RED));
                display.setItem(INFO_SLOT, namedControl(Items.ENDER_PEARL,
                    "Selected: " + selectedPlayerSlots.size() + "/" + MAX_SHARED_ITEMS + " (click inventory items)",
                    ChatFormatting.AQUA));
                display.setItem(SHARE_SLOT, namedControl(Items.EMERALD,
                    selectedPlayerSlots.isEmpty() ? "Select items below first" : "Share Selected Items",
                    selectedPlayerSlots.isEmpty() ? ChatFormatting.GRAY : ChatFormatting.GREEN));
                for (int index = 0; index < selectedPlayerSlots.size() && index < MAX_SHARED_ITEMS; index++) {
                    ItemStack invStack = player.getInventory().getItem(selectedPlayerSlots.get(index));
                    display.setItem(PREVIEW_START + index, invStack.isEmpty() ? ItemStack.EMPTY : invStack.copy());
                }
            };
            refresh.run();
            player.openMenu(new SimpleMenuProvider(
                (containerId, playerInventory, viewer) -> new ChestMenu(MenuType.GENERIC_9x3, containerId,
                    playerInventory, display, PICKER_ROWS) {
                    @Override
                    public ItemStack quickMoveStack(Player quickPlayer, int index) {
                        return ItemStack.EMPTY;
                    }

                    @Override
                    public void clicked(int slotId, int button, ClickType clickType, Player clickPlayer) {
                        if (slotId < 0 || clickType == ClickType.THROW || clickType == ClickType.CLONE
                            || clickType == ClickType.SWAP || clickType == ClickType.QUICK_CRAFT) {
                            return;
                        }
                        if (slotId == CLEAR_SLOT) {
                            selectedPlayerSlots.clear();
                            refresh.run();
                            broadcastChanges();
                            return;
                        }
                        if (slotId == SHARE_SLOT) {
                            List<ItemStack> chosen = new ArrayList<>();
                            for (int invSlot : selectedPlayerSlots) {
                                ItemStack stack = player.getInventory().getItem(invSlot);
                                if (!stack.isEmpty()) {
                                    chosen.add(stack.copy());
                                }
                            }
                            player.closeContainer();
                            if (!chosen.isEmpty()) {
                                shareItemStacks(player, chosen);
                            }
                            return;
                        }
                        if (slotId >= PREVIEW_START && slotId < PREVIEW_START + MAX_SHARED_ITEMS) {
                            int previewIndex = slotId - PREVIEW_START;
                            if (previewIndex < selectedPlayerSlots.size()) {
                                selectedPlayerSlots.remove(previewIndex);
                                refresh.run();
                                broadcastChanges();
                            }
                            return;
                        }
                        if (slotId >= PICKER_SLOTS && slotId < slots.size()) {
                            var menuSlot = slots.get(slotId);
                            if (menuSlot.container instanceof Inventory) {
                                int invSlot = menuSlot.getContainerSlot();
                                ItemStack invStack = player.getInventory().getItem(invSlot);
                                if (!invStack.isEmpty()) {
                                    int existing = selectedPlayerSlots.indexOf(invSlot);
                                    if (existing >= 0) {
                                        selectedPlayerSlots.remove(existing);
                                    } else if (selectedPlayerSlots.size() < MAX_SHARED_ITEMS) {
                                        selectedPlayerSlots.add(invSlot);
                                    }
                                    refresh.run();
                                    broadcastChanges();
                                }
                            }
                        }
                    }
                },
                Component.literal("Share Items")));
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(bridgeMessage("Only players can use this command."));
            return 0;
        }
    }

    private boolean shareItemStacks(ServerPlayer player, List<ItemStack> stacks) {
        List<ItemStack> validStacks = new ArrayList<>();
        List<ItemCard> cards = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ItemCard card = NativeChat.card(stack, player);
            if (card != null) {
                validStacks.add(stack);
                cards.add(card);
            }
        }
        if (cards.isEmpty()) {
            player.sendSystemMessage(bridgeMessage("Could not read the selected item."));
            return false;
        }
        String discordText = cards.stream().map(card -> "[" + card.title() + "]").collect(Collectors.joining(" "));
        if (runtime.config().hasDiscordCredentials() && runtime.config().enabled() && !runtime.sendPlayerMessage(NativeChat.displayName(player), player.getGameProfile().getName(),
            player.getUUID(), discordText, cards)) {
            player.sendSystemMessage(bridgeMessage("Could not send the item to Discord."));
            return false;
        }
        MutableComponent broadcast = Component.literal("<" + player.getGameProfile().getName() + "> ");
        for (int index = 0; index < validStacks.size(); index++) {
            if (index > 0) {
                broadcast.append(Component.literal(" "));
            }
            ItemStack sharedStack = validStacks.get(index);
            ItemCard card = cards.get(index);
            String plainTitle = stripOuterBrackets(sharedStack.getHoverName().getString());
            MutableComponent linked = Component.literal("[" + plainTitle + "]").withStyle(style -> style
                .withColor(TextColor.fromRgb(card.rarityRgb()))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                    new HoverEvent.ItemStackInfo(sharedStack))));
            broadcast.append(linked);
        }
        MinecraftServer current = player.getServer();
        if (current != null) {
            current.getPlayerList().broadcastSystemMessage(broadcast, false);
        }
        return true;
    }

    private static String stripOuterBrackets(String value) {
        String trimmed = value == null ? "" : value.strip();
        while (trimmed.length() >= 2 && trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).strip();
        }
        return trimmed;
    }

    private static ItemStack namedControl(net.minecraft.world.item.Item item, String label, ChatFormatting color) {
        ItemStack stack = new ItemStack(item);
        stack.setHoverName(Component.literal(label)
            .withStyle(style -> style.withItalic(false).withColor(color)));
        return stack;
    }

    private int shareHeldItem(CommandSourceStack source) {
        if (!runtime.config().enableItemSharing()) {
            source.sendFailure(Component.literal("Discord item sharing is currently disabled."));
            return 0;
        }
        try {
            ServerPlayer player = source.getPlayerOrException();
            var stack = player.getMainHandItem();
            if (stack.isEmpty()) {
                stack = player.getOffhandItem();
            }
            if (stack.isEmpty()) {
                source.sendFailure(Component.literal("Hold an item in your hand first."));
                return 0;
            }
            final ItemStack sharedStack = stack;
            ItemCard card = publishItem(player, stack);
            if (card == null) {
                source.sendFailure(Component.literal("Could not send the item to Discord."));
                return 0;
            }
            MutableComponent itemName = sharedStack.getHoverName().copy().withStyle(style -> style
                .withColor(net.minecraft.network.chat.TextColor.fromRgb(card.rarityRgb())).withHoverEvent(
                new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_ITEM,
                    new net.minecraft.network.chat.HoverEvent.ItemStackInfo(sharedStack))));
            MutableComponent broadcast = Component.literal("<" + player.getGameProfile().getName() + "> [")
                .append(itemName).append("]");
            MinecraftServer current = player.getServer();
            if (current != null && !broadcastQuarkShare(player, sharedStack)) {
                current.getPlayerList().broadcastSystemMessage(broadcast, false);
            }
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(Component.literal("Only players can use this command."));
            return 0;
        }
    }

    public static void relayQuarkItem(ServerPlayer player, ItemStack stack) {
        ChromaBridgeForge bridge = instance;
        if (bridge == null || !ModList.get().isLoaded("quark") || !bridge.runtime.config().enableItemSharing()) {
            return;
        }
        try {
            bridge.publishItem(player, stack);
        } catch (RuntimeException | LinkageError exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not relay Quark's shared item", exception);
        }
    }

    private ItemCard publishItem(ServerPlayer player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty() || !runtime.config().enableItemSharing()) {
            return null;
        }
        ItemCard card = NativeChat.card(stack, player);
        if (card == null) {
            return null;
        }
        synchronized (RECENT_ITEM_CARDS) {
            long now = System.nanoTime();
            pruneRecentItemCards(now);
            String key = itemCardKey(player.getUUID(), card);
            if (RECENT_ITEM_CARDS.containsKey(key)) {
                return card;
            }
            if (runtime.config().hasDiscordCredentials() && runtime.config().enabled() && !runtime.sendPlayerMessage(NativeChat.displayName(player),
                player.getGameProfile().getName(), player.getUUID(), "[" + card.title() + "]", List.of(card))) {
                return null;
            }
            RECENT_ITEM_CARDS.put(key, now);
        }
        return card;
    }

    private boolean broadcastQuarkShare(ServerPlayer player, ItemStack stack) {
        if (!ModList.get().isLoaded("quark")) {
            return false;
        }
        try {
            Class<?> messageType = Class.forName("org.violetmoon.quark.base.network.message.ShareItemS2CMessage");
            Object message = messageType.getConstructor(java.util.UUID.class, Component.class, ItemStack.class)
                .newInstance(player.getUUID(), player.getDisplayName(), stack.copy());
            Class<?> zetaType = Class.forName("org.violetmoon.quark.base.Quark");
            Object zeta = zetaType.getField("ZETA").get(null);
            Object network = zeta.getClass().getField("network").get(zeta);
            Class<?> messageInterface = Class.forName("org.violetmoon.zeta.network.IZetaMessage");
            network.getClass().getMethod("sendToAllPlayers", messageInterface, MinecraftServer.class)
                .invoke(network, message, player.getServer());
            return true;
        } catch (ReflectiveOperationException | LinkageError exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not use Quark's item-share chat renderer", exception);
            return false;
        }
    }

    private static boolean wasRecentlyPublished(java.util.UUID playerId, ItemCard card) {
        synchronized (RECENT_ITEM_CARDS) {
            long now = System.nanoTime();
            pruneRecentItemCards(now);
            return RECENT_ITEM_CARDS.containsKey(itemCardKey(playerId, card));
        }
    }

    private static void rememberPublishedCard(java.util.UUID playerId, ItemCard card) {
        synchronized (RECENT_ITEM_CARDS) {
            long now = System.nanoTime();
            pruneRecentItemCards(now);
            RECENT_ITEM_CARDS.put(itemCardKey(playerId, card), now);
        }
    }

    private static void pruneRecentItemCards(long now) {
        RECENT_ITEM_CARDS.entrySet().removeIf(entry -> now - entry.getValue() > ITEM_CARD_DEDUPE_NANOS);
    }

    private static String itemCardKey(java.util.UUID playerId, ItemCard card) {
        return playerId + "|" + card.itemId() + "|" + card.title() + "|" + card.count() + "|" + card.details();
    }

    private int reportConfigFailure(CommandSourceStack source, IOException exception) {
        LOGGER.log(System.Logger.Level.ERROR, "Could not persist ChromaBridge configuration", exception);
        source.sendFailure(bridgeMessage("Could not save configuration."));
        return 0;
    }

    private static MutableComponent bridgeMessage(String text) {
        return Component.literal("[ChromaBridge] ").withStyle(style -> style.withColor(0x55FFFF))
            .append(Component.literal(text).withStyle(style -> style.withColor(0xFFFFFF)));
    }
}
