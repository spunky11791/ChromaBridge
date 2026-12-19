package com.spunky.chromabridge.fabric;

import com.spunky.chromabridge.BridgeConfig;
import com.spunky.chromabridge.BridgeRuntime;
import com.spunky.chromabridge.BridgeConfigStore;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.api.ModInitializer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStackTemplate;

public final class ChromaBridgeFabric implements ModInitializer {
    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final int PICKER_ROWS = 3, PICKER_SLOTS = 27, PREVIEW_START = 9, MAX_SHARED_ITEMS = 9, CLEAR_SLOT = 0, INFO_SLOT = 4, SHARE_SLOT = 8;
    private final BridgeConfigStore configStore = new BridgeConfigStore(
        FabricLoader.getInstance().getConfigDir().resolve("chromabridge.toml")
    );
    private final BridgeRuntime runtime = new BridgeRuntime(configStore, this::onDiscordMessage, this::onConnectionChanged);
    private volatile MinecraftServer server;
    static volatile com.mojang.brigadier.CommandDispatcher<CommandSourceStack> registeredDispatcher;
    private final java.util.concurrent.atomic.AtomicInteger unmatchedLogs = new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public void onInitialize() {
        try {
            runtime.reload();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load ChromaBridge configuration", exception);
        }
        ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(stoppingServer -> runtime.serverStopping());
        ServerLifecycleEvents.SERVER_STOPPED.register(stoppedServer -> {
            server = null;
            runtime.close();
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, joinedServer) -> {
            if (runtime.config().showJoinLeaveMessages()) {
                sendEvent(handler.player, "join", handler.player.nameAndId().name());
            }
            updatePlayerStatus();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, disconnectedServer) -> {
            if (runtime.config().showJoinLeaveMessages()) {
                sendEvent(handler.player, "leave", handler.player.nameAndId().name());
            }
            updatePlayerStatus(handler.player.getUUID());
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player && runtime.config().showDeathMessages()) {
                sendEvent(player, "death", player.nameAndId().name(), "died");
            }
        });
        ServerMessageEvents.GAME_MESSAGE.register((gameServer, message, overlay) -> {
            if (!overlay) {
                relayServerAnnouncement(message);
            }
            if (runtime.config().showAdvancements() && !overlay) {
                var announcement = NativeChat.advancementAnnouncement(message);
                if (announcement != null) {
                    List<ServerPlayer> matches = gameServer.getPlayerList().getPlayers().stream()
                        .filter(player -> player.nameAndId().name().equals(announcement.playerName())
                            || player.getDisplayName().getString().equals(announcement.playerName()))
                        .toList();
                    if (matches.size() == 1) {
                        ServerPlayer player = matches.get(0);
                        sendEvent(player, "advancement", player.nameAndId().name(), announcement.title());
                    }
                }
            }
        });
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, parameters) -> {
            if (FtbTeamsChat.isPlayerChatRedirected(sender)) {
                return;
            }
            String chatKey = message.decoratedContent().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc ? tc.getKey() : null;
            if (!com.spunky.chromabridge.PublicChatFilter.isPublicChat(chatKey, message.decoratedContent().getString(), message.signedContent(), runtime.config().ignoredChatPrefixes())) {
                return;
            }
            if (runtime.config().enabled()) {
                String rawText = message.signedContent();
                boolean itemSharing = runtime.config().enableItemSharing();
                List<com.spunky.chromabridge.ItemCard> cards = itemSharing
                    ? NativeChat.cards(message.decoratedContent(), rawText, sender) : List.of();
                boolean unmatched = itemSharing && cards.isEmpty() && NativeChat.hasLabel(message.decoratedContent(), rawText);
                if (itemSharing && (runtime.config().debugItemCards() || (unmatched && unmatchedLogs.getAndIncrement() < 5))) {
                    LOGGER.log(System.Logger.Level.INFO, "Item-card {0}: {1}, cards={2}",
                        unmatched ? "unmatched label" : "debug",
                        NativeChat.describe(message.decoratedContent(), rawText, sender),
                        cards.stream().map(com.spunky.chromabridge.ItemCard::title).toList());
                }
                runtime.sendPlayerMessage(NativeChat.displayName(sender), sender.nameAndId().name(),
                    sender.getUUID(), rawText, cards);
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(Commands.literal("discord")
                .executes(context -> showDiscord(context.getSource()))));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(Commands.literal("showitem")
                .executes(c -> runtime.config().enableShowItemCommand() ? shareHeldItem(c.getSource()) : fail(c.getSource(), "The /showitem command is disabled by the server owner."))));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(Commands.literal("showitems")
                .executes(c -> runtime.config().enableShowItemCommand() ? openItemPicker(c.getSource()) : fail(c.getSource(), "The /showitems command is disabled by the server owner."))));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            registeredDispatcher = dispatcher;
            dispatcher.register(Commands.literal("chromabridge")
                .requires(source -> true)
                .executes(c -> showHelp(c.getSource()))
                .then(Commands.literal("help").executes(c -> showHelp(c.getSource())))
                .then(Commands.literal("status").executes(c -> showStatus(c.getSource())))
                .then(Commands.literal("on").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setEnabled(c.getSource(), true)))
                .then(Commands.literal("off").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setEnabled(c.getSource(), false)))
                .then(Commands.literal("itemsharing").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .then(Commands.literal("on").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setItemSharing(c.getSource(), true)))
                    .then(Commands.literal("off").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setItemSharing(c.getSource(), false))))
                .then(Commands.literal("servermessages").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .then(Commands.literal("on").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setServerMessages(c.getSource(), true)))
                    .then(Commands.literal("off").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setServerMessages(c.getSource(), false))))
                .then(Commands.literal("namebrackets").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .then(Commands.literal("on").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setAngleNames(c.getSource(), true)))
                    .then(Commands.literal("off").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> setAngleNames(c.getSource(), false))))
                .then(Commands.literal("itemdump").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .executes(c -> dumpHeldItem(c.getSource()))
                    .then(Commands.literal("raw").executes(c -> dumpHeldItemRaw(c.getSource()))))
                .then(Commands.literal("reload").requires(Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER))).executes(c -> reload(c.getSource()))));
        });
        LOGGER.log(System.Logger.Level.INFO, "ChromaBridge initialized for Fabric 26.4");
    }

    private void relayServerAnnouncement(Component message) {
        if (!runtime.config().enabled() || !runtime.config().showServerMessages()
            || !(message.getContents() instanceof TranslatableContents contents)
            || !"chat.type.announcement".equals(contents.getKey())) {
            return;
        }
        Object[] arguments = contents.getArgs();
        if (arguments.length == 2 && arguments[0] instanceof Component source
            && "Server".equals(source.getString()) && arguments[1] instanceof Component text) {
            runtime.sendPlayerMessage("Server", "Server", new UUID(0L, 0L), text.getString(), List.of());
        }
    }

    private static boolean isOperator(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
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
        if (isOperator(source)) {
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

    private int fail(CommandSourceStack source, String message) {
        source.sendFailure(bridgeMessage(message));
        return 0;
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
                .withClickEvent(new net.minecraft.network.chat.ClickEvent.OpenUrl(java.net.URI.create(invite.trim())))));
        return 1;
    }

    private int setEnabled(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setEnabled(enabled);
            sendFeedback(source, bridgeMessage("Relay " + (enabled ? "enabled" : "disabled") + "."));
            return 1;
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "Could not persist ChromaBridge relay state", exception);
            source.sendFailure(bridgeMessage("Could not save configuration."));
            return 0;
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
                    current.getPlayerList().getPlayers().stream()
                        .filter(player -> player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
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
                    .map(player -> player.nameAndId().name())
                    .sorted(String.CASE_INSENSITIVE_ORDER).collect(java.util.stream.Collectors.joining(", "));
                String language = runtime.config().defaultLanguage();
                runtime.sendServerMessage(names.isBlank()
                    ? com.spunky.chromabridge.BridgeTranslations.text(language, language, "players_empty")
                    : com.spunky.chromabridge.BridgeTranslations.text(language, language, "players_online", names));
                return;
            }
            MutableComponent messageComponent = Component.literal("[Discord] ")
                .withStyle(style -> style.withColor(0x5865F2));
            messageComponent.append(Component.literal(message.author()).withStyle(style -> style.withColor(0xFFFFFF)));
            messageComponent.append(Component.literal(": ").withStyle(style -> style.withColor(0xFFFFFF)));
            for (com.spunky.chromabridge.DiscordText.Segment segment : message.segments()) {
                MutableComponent part = Component.literal(segment.text()).withStyle(style -> style.withColor(0xFFFFFF));
                if (segment.hasEmojiHover()) {
                    part = part.withStyle(style -> style.withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(
                        Component.literal("Emoji: " + segment.emojiName()))));
                }
                messageComponent.append(part);
            }
            current.getPlayerList().broadcastSystemMessage(messageComponent, false);
        });
    }

    private void onServerStarted(MinecraftServer startedServer) {
        server = startedServer;
        try {
            runtime.reload();
            updatePlayerStatus();
            runtime.serverStarted();
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "Could not reload ChromaBridge configuration", exception);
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
            default -> 0xED4245;
        };
        runtime.sendPlayerEvent(serverPlayer.nameAndId().name(), serverPlayer.getUUID(), key,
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
                .map(player -> player.nameAndId().name()).toList(),
                current.getPlayerList().getMaxPlayers());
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

    private int dumpHeldItemRaw(CommandSourceStack source) {
        return dumpHeldItem(source, true);
    }

    private int dumpHeldItem(CommandSourceStack source) {
        return dumpHeldItem(source, false);
    }

    private int dumpHeldItem(CommandSourceStack source, boolean raw) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            var held = player.getMainHandItem();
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

    private int openItemPicker(CommandSourceStack source) {
        if (!runtime.config().enableItemSharing()) {
            source.sendFailure(bridgeMessage("Discord item sharing is currently disabled."));
            return 0;
        }
        try {
            ServerPlayer player = source.getPlayerOrException();
            net.minecraft.world.SimpleContainer display = new net.minecraft.world.SimpleContainer(PICKER_SLOTS);
            List<Integer> selectedPlayerSlots = new java.util.ArrayList<>();
            Runnable refresh = () -> {
                for (int slot = 0; slot < PICKER_SLOTS; slot++) {
                    display.setItem(slot, net.minecraft.world.item.ItemStack.EMPTY);
                }
                display.setItem(CLEAR_SLOT, namedControl(net.minecraft.world.item.Items.BARRIER, "Clear Selection", ChatFormatting.RED));
                display.setItem(INFO_SLOT, namedControl(net.minecraft.world.item.Items.ENDER_PEARL,
                    "Selected: " + selectedPlayerSlots.size() + "/" + MAX_SHARED_ITEMS + " (click inventory items)",
                    ChatFormatting.AQUA));
                display.setItem(SHARE_SLOT, namedControl(net.minecraft.world.item.Items.EMERALD,
                    selectedPlayerSlots.isEmpty() ? "Select items below first" : "Share Selected Items",
                    selectedPlayerSlots.isEmpty() ? ChatFormatting.GRAY : ChatFormatting.GREEN));
                for (int index = 0; index < selectedPlayerSlots.size() && index < MAX_SHARED_ITEMS; index++) {
                    net.minecraft.world.item.ItemStack invStack = player.getInventory().getItem(selectedPlayerSlots.get(index));
                    display.setItem(PREVIEW_START + index, invStack.isEmpty() ? net.minecraft.world.item.ItemStack.EMPTY : invStack.copy());
                }
            };
            refresh.run();
            player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (containerId, playerInventory, viewer) -> new net.minecraft.world.inventory.ChestMenu(net.minecraft.world.inventory.MenuType.GENERIC_9x3, containerId,
                    playerInventory, display, PICKER_ROWS) {
                    @Override
                    public net.minecraft.world.item.ItemStack quickMoveStack(net.minecraft.world.entity.player.Player quickPlayer, int index) {
                        return net.minecraft.world.item.ItemStack.EMPTY;
                    }

                    @Override
                    public void clicked(int slotId, int button, net.minecraft.world.inventory.ContainerInput clickType, net.minecraft.world.entity.player.Player clickPlayer) {
                        if (slotId < 0 || clickType == net.minecraft.world.inventory.ContainerInput.THROW || clickType == net.minecraft.world.inventory.ContainerInput.CLONE
                            || clickType == net.minecraft.world.inventory.ContainerInput.SWAP || clickType == net.minecraft.world.inventory.ContainerInput.QUICK_CRAFT) {
                            return;
                        }
                        if (slotId == CLEAR_SLOT) {
                            selectedPlayerSlots.clear();
                            refresh.run();
                            broadcastChanges();
                            return;
                        }
                        if (slotId == SHARE_SLOT) {
                            List<net.minecraft.world.item.ItemStack> chosen = new java.util.ArrayList<>();
                            for (int invSlot : selectedPlayerSlots) {
                                net.minecraft.world.item.ItemStack stack = player.getInventory().getItem(invSlot);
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
                            if (menuSlot.container instanceof net.minecraft.world.entity.player.Inventory) {
                                int invSlot = menuSlot.getContainerSlot();
                                net.minecraft.world.item.ItemStack invStack = player.getInventory().getItem(invSlot);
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

    private int shareHeldItem(CommandSourceStack source) {
        if (!runtime.config().enableItemSharing()) {
            source.sendFailure(bridgeMessage("Discord item sharing is currently disabled."));
            return 0;
        }
        try {
            ServerPlayer player = source.getPlayerOrException();
            net.minecraft.world.item.ItemStack stack = player.getMainHandItem();
            if (stack.isEmpty()) {
                stack = player.getOffhandItem();
            }
            if (stack.isEmpty()) {
                source.sendFailure(bridgeMessage("Hold an item in your hand first."));
                return 0;
            }
            return shareItemStacks(player, List.of(stack.copy())) ? 1 : 0;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(bridgeMessage("Only players can use this command."));
            return 0;
        }
    }

    private boolean shareItemStacks(ServerPlayer player, List<net.minecraft.world.item.ItemStack> stacks) {
        List<net.minecraft.world.item.ItemStack> validStacks = new java.util.ArrayList<>();
        List<com.spunky.chromabridge.ItemCard> cards = new java.util.ArrayList<>();
        for (net.minecraft.world.item.ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            com.spunky.chromabridge.ItemCard card = NativeChat.card(stack, player);
            if (card != null) {
                validStacks.add(stack);
                cards.add(card);
            }
        }
        if (cards.isEmpty()) {
            player.sendSystemMessage(bridgeMessage("Could not read the selected item."));
            return false;
        }
        String discordText = cards.stream().map(card -> "[" + card.title() + "]").collect(java.util.stream.Collectors.joining(" "));
        if (runtime.config().hasDiscordCredentials() && runtime.config().enabled() && !runtime.sendPlayerMessage(NativeChat.displayName(player), player.nameAndId().name(),
            player.getUUID(), discordText, cards)) {
            player.sendSystemMessage(bridgeMessage("Could not send the item to Discord."));
            return false;
        }
        MutableComponent broadcast = Component.literal("<" + player.nameAndId().name() + "> ");
        for (int index = 0; index < validStacks.size(); index++) {
            if (index > 0) {
                broadcast.append(Component.literal(" "));
            }
            net.minecraft.world.item.ItemStack sharedStack = validStacks.get(index);
            com.spunky.chromabridge.ItemCard card = cards.get(index);
            String plainTitle = stripOuterBrackets(sharedStack.getHoverName().getString());
            MutableComponent linked = Component.literal("[" + plainTitle + "]").withStyle(style -> style
                .withColor(net.minecraft.network.chat.TextColor.fromRgb(card.rarityRgb()))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowItem(ItemStackTemplate.fromNonEmptyStack(sharedStack))));
            broadcast.append(linked);
        }
        MinecraftServer current = player.level().getServer();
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

    private static net.minecraft.world.item.ItemStack namedControl(net.minecraft.world.item.Item item, String label, ChatFormatting color) {
        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(label)
            .withStyle(style -> style.withItalic(false).withColor(color)));
        return stack;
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
