package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.BridgeConfig;
import com.spunky.chromabridge.BridgeRuntime;
import com.spunky.chromabridge.BridgeConfigStore;
import com.spunky.chromabridge.ItemCard;
import net.minecraftforge.eventbus.api.EventPriority;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.ChatFormatting;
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
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.filter.AbstractFilter;

@Mod("chromabridge")
public final class ChromaBridgeForge {
    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final String SCREEN_DIST_MESSAGE =
        "Attempted to load class net/minecraft/client/gui/screens/Screen for invalid dist DEDICATED_SERVER";
    private static final int MAX_SHARED_ITEMS = 9;
    private static final int CLEAR_SLOT = 0;
    private static final int PROMPT_SLOT = 4;
    private static final int SHARE_SLOT = 8;
    private static final int PREVIEW_START_SLOT = 9;
    private static final int PICKER_SLOTS = 27;

    private final BridgeConfigStore configStore = new BridgeConfigStore(
        FMLPaths.CONFIGDIR.get().resolve("chromabridge.toml")
    );
    private final BridgeRuntime runtime = new BridgeRuntime(configStore, this::onDiscordMessage, this::onConnectionChanged);
    private volatile MinecraftServer server;
    private final java.util.concurrent.atomic.AtomicInteger unmatchedLogs = new java.util.concurrent.atomic.AtomicInteger();

    public ChromaBridgeForge() {
        installScreenDistFilter();
        try {
            runtime.reload();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load ChromaBridge configuration", exception);
        }
        MinecraftForge.EVENT_BUS.addListener(this::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onServerChat);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onCommand);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(this::onLivingDeath);
        MinecraftForge.EVENT_BUS.addListener(this::onAdvancement);
        LOGGER.log(System.Logger.Level.INFO, "ChromaBridge initialized for Forge 1.18.2");
    }

    private static void installScreenDistFilter() {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getConfiguration().addFilter(new AbstractFilter() {
            @Override
            public Filter.Result filter(LogEvent event) {
                if (event != null && event.getMessage() != null
                    && event.getMessage().getFormattedMessage().contains(SCREEN_DIST_MESSAGE)) {
                    return Filter.Result.DENY;
                }
                return Filter.Result.NEUTRAL;
            }
        });
        context.updateLoggers();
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

    private void onAdvancement(net.minecraftforge.event.entity.player.AdvancementEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || !runtime.config().showAdvancements()) {
            return;
        }
        net.minecraft.advancements.DisplayInfo display = event.getAdvancement().getDisplay();
        if (display != null && display.shouldAnnounceChat()) {
            String title = display.getTitle().getString();
            if (!title.isBlank()) {
                sendEvent(player, "advancement", player.getGameProfile().getName(), title);
            }
        }
    }

    private void sendEvent(Object player, String key, Object... arguments) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        String fallback = runtime.config().defaultLanguage();
        String language = com.spunky.chromabridge.BridgeTranslations.selectLocale(serverPlayer.getLanguage(), fallback);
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

    private void updatePlayerStatus(UUID excludedPlayerId) {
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
        String chatKey = event.getComponent() instanceof net.minecraft.network.chat.TranslatableComponent tc ? tc.getKey() : null;
        if (!com.spunky.chromabridge.PublicChatFilter.isPublicChat(chatKey, event.getComponent().getString(), event.getMessage(), runtime.config().ignoredChatPrefixes())) {
            return;
        }
        if (runtime.config().enabled()) {
            ServerPlayer player = event.getPlayer();
            String content = event.getMessage();
            boolean itemSharing = runtime.config().enableItemSharing();
            List<ItemCard> cards = itemSharing
                ? NativeChat.cards(event.getComponent(), content, player) : List.of();
            boolean unmatched = itemSharing && cards.isEmpty() && NativeChat.hasLabel(event.getComponent(), content);
            if (itemSharing && (runtime.config().debugItemCards() || (unmatched && unmatchedLogs.getAndIncrement() < 5))) {
                LOGGER.log(System.Logger.Level.INFO, "Item-card {0}: {1}, cards={2}",
                    unmatched ? "unmatched label" : "debug",
                    NativeChat.describe(event.getComponent(), content, player),
                    cards.stream().map(ItemCard::title).toList());
            }
            runtime.sendPlayerMessage(NativeChat.displayName(player), player.getGameProfile().getName(),
                player.getUUID(), content, cards);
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
        String label = connected ? "reconnected" : "disconnected";
        LOGGER.log(System.Logger.Level.INFO, "[ChromaBridge] Discord relay " + label);
        MinecraftServer current = server;
        if (current != null) {
            current.execute(() -> {
                if (server == current && runtime.config().announceConnectionStatus()) {
                    MutableComponent message = bridgeHeader();
                    appendStatusLine(message, "Discord Relay: ", connected ? "Reconnected" : "Disconnected",
                        connected ? ChatFormatting.GREEN : ChatFormatting.RED);
                    current.getPlayerList().getPlayers().stream().filter(player -> player.hasPermissions(2))
                        .forEach(player -> player.sendMessage(message, new UUID(0L, 0L)));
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
            MutableComponent rendered = new TextComponent("[Discord] ").withStyle(style ->
                style.withColor(TextColor.fromRgb(0x5865F2)));
            rendered.append(new TextComponent(message.author()).withStyle(style ->
                style.withColor(TextColor.fromRgb(0xFFFFFF))));
            rendered.append(new TextComponent(": ").withStyle(ChatFormatting.WHITE));
            for (com.spunky.chromabridge.DiscordText.Segment segment : message.segments()) {
                MutableComponent part = new TextComponent(segment.text()).withStyle(ChatFormatting.WHITE);
                if (segment.hasEmojiHover()) {
                    part = part.withStyle(style -> style.withHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT,
                        new TextComponent("Emoji: " + segment.emojiName()))));
                }
                rendered.append(part);
            }
            current.getPlayerList().broadcastMessage(rendered, ChatType.SYSTEM, new UUID(0L, 0L));
        });
    }

    private void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("discord")
            .requires(source -> runtime.config().enableDiscordCommand())
            .executes(context -> showDiscordInvite(context.getSource())));
        event.getDispatcher().register(Commands.literal("showitem")
            .requires(source -> runtime.config().enableShowItemCommand())
            .executes(context -> shareHeldItem(context.getSource())));
        event.getDispatcher().register(Commands.literal("showitems")
            .requires(source -> runtime.config().enableShowItemCommand())
            .executes(context -> openItemPicker(context.getSource())));
        event.getDispatcher().register(Commands.literal("chromabridge")
            .requires(source -> true)
            .executes(context -> showCommandHelp(context.getSource()))
            .then(Commands.literal("help").executes(context -> showCommandHelp(context.getSource())))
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
                    .executes(context -> setAngleBracketChatNames(context.getSource(), true)))
                .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                    .executes(context -> setAngleBracketChatNames(context.getSource(), false))))
            .then(Commands.literal("itemdump").requires(source -> source.hasPermission(2))
                .executes(context -> dumpHeldItem(context.getSource()))
                .then(Commands.literal("raw").executes(context -> dumpHeldItemRaw(context.getSource()))))
            .then(Commands.literal("reload").requires(source -> source.hasPermission(2))
                .executes(context -> reload(context.getSource()))));
    }

    private int showCommandHelp(CommandSourceStack source) {
        MutableComponent message = bridgeHeader();
        if (runtime.config().enableDiscordCommand()) {
            appendStatusLine(message, "/discord", " - Discord invite link", ChatFormatting.AQUA);
        }
        if (runtime.config().enableShowItemCommand()) {
            appendStatusLine(message, "/showitem", " - Share held item", ChatFormatting.AQUA);
            appendStatusLine(message, "/showitems", " - Opens a window to share multiple items", ChatFormatting.AQUA);
        }
        appendStatusLine(message, "/chromabridge status", " - Relay & config status", ChatFormatting.AQUA);
        if (source.hasPermission(2)) {
            appendStatusLine(message, "/chromabridge on|off", " - Toggle relay", ChatFormatting.AQUA);
            appendStatusLine(message, "/chromabridge itemsharing on|off", " - Toggle item sharing", ChatFormatting.AQUA);
            appendStatusLine(message, "/chromabridge servermessages on|off", " - Toggle /say relay", ChatFormatting.AQUA);
            appendStatusLine(message, "/chromabridge namebrackets on|off", " - Toggle name brackets", ChatFormatting.AQUA);
            appendStatusLine(message, "/chromabridge itemdump", " - Inspect held item data", ChatFormatting.AQUA);
            appendStatusLine(message, "/chromabridge reload", " - Reload configuration", ChatFormatting.AQUA);
        }
        sendFeedback(source, message);
        return 1;
    }

    private static void sendFeedback(CommandSourceStack source, net.minecraft.network.chat.Component message) {
        if (source.getEntity() instanceof ServerPlayer player) {
            player.sendMessage(message, new UUID(0L, 0L));
        } else {
            source.sendSuccess(message, false);
        }
    }

    private int showStatus(CommandSourceStack source) {
        BridgeConfig config = runtime.config();
        BridgeRuntime.StatusSnapshot status = runtime.statusSnapshot();
        sendFeedback(source, statusMessage(config, status));
        return 1;
    }

    static MutableComponent statusMessage(BridgeConfig config, BridgeRuntime.StatusSnapshot status) {
        MutableComponent message = bridgeHeader();
        appendStatusLine(message, "Relay: ", status.relayEnabled() ? "Enabled" : "Disabled",
            status.relayEnabled() ? ChatFormatting.GREEN : ChatFormatting.RED);
        appendStatusLine(message, "Connection: ", status.connected() ? "Connected" : "Disconnected",
            status.connected() ? ChatFormatting.GREEN : ChatFormatting.RED);
        appendStatusLine(message, "Discord: ",
            status.guildName() == null || status.guildName().isBlank() ? "Unavailable" : status.guildName(),
            ChatFormatting.WHITE);
        if (status.guildName() != null && !status.guildName().isBlank()) {
            message.append(new TextComponent(" (#" + availableName(status.channelName()) + ")")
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

    private int showDiscordInvite(CommandSourceStack source) {
        if (!runtime.config().enableDiscordCommand()) {
            source.sendFailure(statusNotice("Discord Command: ", "Disabled", ChatFormatting.RED));
            return 0;
        }
        String inviteUrl = runtime.config().inviteUrl();
        if (inviteUrl == null || inviteUrl.isBlank()) {
            source.sendFailure(statusNotice("Invite URL: ", "Not configured", ChatFormatting.RED));
            return 0;
        }
        String safeUrl = inviteUrl.trim();
        try {
            URI invite = URI.create(safeUrl);
            if (!"https".equalsIgnoreCase(invite.getScheme()) || invite.getHost() == null) {
                throw new IllegalArgumentException("Invite URL must use HTTPS");
            }
        } catch (IllegalArgumentException exception) {
            source.sendFailure(statusNotice("Invite URL: ", "Invalid", ChatFormatting.RED));
            return 0;
        }
        MutableComponent message = bridgeHeader();
        message.append(new TextComponent("\nDiscord: ").withStyle(ChatFormatting.WHITE));
        message.append(new TextComponent("Join the Discord server")
            .withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, safeUrl))));
        sendFeedback(source, message);
        return 1;
    }

    private static MutableComponent bridgeHeader() {
        return new TextComponent("[ChromaBridge]").withStyle(ChatFormatting.AQUA);
    }

    private static MutableComponent statusNotice(String label, String value, ChatFormatting color) {
        MutableComponent message = bridgeHeader();
        appendStatusLine(message, label, value, color);
        return message;
    }

    private static void appendStatusLine(MutableComponent message, String label, String value, ChatFormatting color) {
        message.append(new TextComponent("\n" + label).withStyle(ChatFormatting.WHITE));
        message.append(new TextComponent(value).withStyle(color));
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

    private int setEnabled(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setEnabled(enabled);
            sendFeedback(source, statusNotice("Relay: ", enabled ? "Enabled" : "Disabled",
                enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
            return 1;
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "Could not persist ChromaBridge relay state", exception);
            source.sendFailure(statusNotice("Configuration: ", "Save failed", ChatFormatting.RED));
            return 0;
        }
    }

    private int setItemSharing(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setItemSharing(enabled);
            sendFeedback(source, statusNotice("Item Sharing: ", enabled ? "ON" : "OFF",
                enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int setServerMessages(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setShowServerMessages(enabled);
            sendFeedback(source, statusNotice("Server Messages: ", enabled ? "ON" : "OFF",
                enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int setAngleBracketChatNames(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setAngleBracketChatNames(enabled);
            sendFeedback(source, statusNotice("Name Brackets: ", enabled ? "ON" : "OFF",
                enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int reload(CommandSourceStack source) {
        try {
            BridgeConfig config = runtime.reload();
            updatePlayerStatus();
            MutableComponent message = bridgeHeader();
            appendStatusLine(message, "Configuration: ", "Reloaded", ChatFormatting.GREEN);
            appendStatusLine(message, "Relay: ", config.enabled() ? "Enabled" : "Disabled",
                config.enabled() ? ChatFormatting.GREEN : ChatFormatting.RED);
            sendFeedback(source, message);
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
            ItemStack held = player.getMainHandItem();
            if (held.isEmpty()) {
                source.sendFailure(statusNotice("Held Item: ", "Empty", ChatFormatting.RED));
                return 0;
            }
            List<String> lines = raw ? NativeChat.dumpRaw(held, player) : NativeChat.dump(held, player);
            if (raw) {
                LOGGER.log(System.Logger.Level.INFO, "itemdump raw:\n{0}", NativeChat.dumpRawFull(held));
            } else {
                LOGGER.log(System.Logger.Level.INFO, "itemdump:\n{0}", String.join("\n", lines));
            }
            MutableComponent message = bridgeHeader();
            for (String line : lines) {
                appendStatusLine(message, "", line, ChatFormatting.WHITE);
            }
            sendFeedback(source, message);
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(statusNotice("Command: ", "Players only", ChatFormatting.RED));
            return 0;
        }
    }

    private int shareHeldItem(CommandSourceStack source) {
        if (!runtime.config().enableItemSharing()) {
            source.sendFailure(statusNotice("Item Sharing: ", "Disabled", ChatFormatting.RED));
            return 0;
        }
        try {
            ServerPlayer player = source.getPlayerOrException();
            ItemStack stack = player.getMainHandItem();
            if (stack.isEmpty()) {
                stack = player.getOffhandItem();
            }
            if (stack.isEmpty()) {
                source.sendFailure(statusNotice("Held Item: ", "Empty", ChatFormatting.RED));
                return 0;
            }
            return shareStacks(source, player, List.of(stack.copy())) ? 1 : 0;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(statusNotice("Command: ", "Players only", ChatFormatting.RED));
            return 0;
        }
    }

    private int openItemPicker(CommandSourceStack source) {
        if (!runtime.config().enableItemSharing()) {
            source.sendFailure(statusNotice("Item Sharing: ", "Disabled", ChatFormatting.RED));
            return 0;
        }
        try {
            ServerPlayer player = source.getPlayerOrException();
            player.openMenu(new SimpleMenuProvider(
                (containerId, playerInventory, viewer) -> new ItemSharePickerMenu(containerId, playerInventory, player),
                new TextComponent("Share Items")
            ));
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(statusNotice("Command: ", "Players only", ChatFormatting.RED));
            return 0;
        }
    }

    private boolean shareStacks(CommandSourceStack source, ServerPlayer player, List<ItemStack> stacks) {
        List<ItemStack> validStacks = new ArrayList<>();
        List<ItemCard> cards = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ItemStack copy = stack.copy();
            ItemCard card = NativeChat.card(copy, player);
            if (card == null) {
                continue;
            }
            validStacks.add(copy);
            cards.add(card);
            labels.add("[" + card.title() + "]");
        }
        if (cards.isEmpty()) {
            source.sendFailure(statusNotice("Held Item: ", "Unreadable", ChatFormatting.RED));
            return false;
        }
        if (runtime.config().hasDiscordCredentials() && runtime.config().enabled() && !runtime.sendPlayerMessage(NativeChat.displayName(player), player.getGameProfile().getName(),
            player.getUUID(), String.join(" ", labels), cards)) {
            source.sendFailure(statusNotice("Discord: ", "Send failed", ChatFormatting.RED));
            return false;
        }
        MutableComponent broadcast = new TextComponent("<" + player.getGameProfile().getName() + "> ");
        for (int index = 0; index < validStacks.size(); index++) {
            if (index > 0) {
                broadcast.append(" ");
            }
            final ItemStack sharedStack = validStacks.get(index);
            final int rarityRgb = cards.get(index).rarityRgb();
            MutableComponent itemName = sharedStack.getDisplayName().copy().withStyle(style -> style
                .withColor(TextColor.fromRgb(rarityRgb)).withHoverEvent(
                    new HoverEvent(HoverEvent.Action.SHOW_ITEM,
                        new HoverEvent.ItemStackInfo(sharedStack))));
            broadcast.append(itemName);
        }
        MinecraftServer current = player.getServer();
        if (current != null) {
            current.getPlayerList().broadcastMessage(broadcast, ChatType.SYSTEM, player.getUUID());
        }
        return true;
    }

    private final class ItemSharePickerMenu extends ChestMenu {
        private final SimpleContainer container;
        private final ServerPlayer owner;
        private final Set<Integer> selectedPlayerSlots = new LinkedHashSet<>();

        private ItemSharePickerMenu(int containerId, Inventory playerInventory, ServerPlayer owner) {
            this(containerId, playerInventory, new SimpleContainer(PICKER_SLOTS), owner);
        }

        private ItemSharePickerMenu(int containerId, Inventory playerInventory,
                                    SimpleContainer container, ServerPlayer owner) {
            super(MenuType.GENERIC_9x3, containerId, playerInventory, container, 3);
            this.container = container;
            this.owner = owner;
            refresh();
        }

        private void refresh() {
            container.clearContent();
            container.setItem(CLEAR_SLOT, namedControl(Items.BARRIER, "Clear Selection", ChatFormatting.RED));
            container.setItem(PROMPT_SLOT, namedControl(Items.ENDER_PEARL,
                "Select items to share (" + selectedPlayerSlots.size() + "/" + MAX_SHARED_ITEMS + ")",
                ChatFormatting.AQUA));
            container.setItem(SHARE_SLOT, namedControl(Items.EMERALD,
                selectedPlayerSlots.isEmpty() ? "Share Selected Items" : "Share (" + selectedPlayerSlots.size() + ")",
                selectedPlayerSlots.isEmpty() ? ChatFormatting.GRAY : ChatFormatting.GREEN));
            int previewSlot = PREVIEW_START_SLOT;
            for (int playerSlot : selectedPlayerSlots) {
                if (previewSlot >= PREVIEW_START_SLOT + MAX_SHARED_ITEMS) {
                    break;
                }
                ItemStack stack = owner.getInventory().getItem(playerSlot);
                if (!stack.isEmpty()) {
                    container.setItem(previewSlot++, stack.copy());
                }
            }
            broadcastChanges();
        }

        private ItemStack namedControl(net.minecraft.world.item.Item item, String label, ChatFormatting color) {
            ItemStack control = new ItemStack(item);
            control.setHoverName(new TextComponent(label).withStyle(style -> style.withColor(color).withItalic(false)));
            return control;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (slotId < 0) {
                return;
            }
            if (slotId == CLEAR_SLOT) {
                selectedPlayerSlots.clear();
                refresh();
                return;
            }
            if (slotId == SHARE_SLOT) {
                List<ItemStack> chosen = new ArrayList<>();
                for (int invSlot : selectedPlayerSlots) {
                    ItemStack stack = owner.getInventory().getItem(invSlot);
                    if (!stack.isEmpty()) {
                        chosen.add(stack.copy());
                    }
                }
                selectedPlayerSlots.clear();
                owner.closeContainer();
                if (!chosen.isEmpty()) {
                    shareStacks(owner.createCommandSourceStack(), owner, chosen);
                }
                return;
            }
            if (slotId >= PREVIEW_START_SLOT && slotId < PREVIEW_START_SLOT + MAX_SHARED_ITEMS) {
                int removeIndex = slotId - PREVIEW_START_SLOT;
                List<Integer> list = new ArrayList<>(selectedPlayerSlots);
                if (removeIndex < list.size()) {
                    selectedPlayerSlots.remove(list.get(removeIndex));
                    refresh();
                }
                return;
            }
            if (slotId >= PICKER_SLOTS && slotId < this.slots.size()) {
                int invIndex = this.slots.get(slotId).getContainerSlot();
                ItemStack clickedStack = owner.getInventory().getItem(invIndex);
                if (!clickedStack.isEmpty()) {
                    if (selectedPlayerSlots.contains(invIndex)) {
                        selectedPlayerSlots.remove(invIndex);
                    } else if (selectedPlayerSlots.size() < MAX_SHARED_ITEMS) {
                        selectedPlayerSlots.add(invIndex);
                    }
                    refresh();
                }
            }
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }
    }

    private int reportConfigFailure(CommandSourceStack source, IOException exception) {
        LOGGER.log(System.Logger.Level.ERROR, "Could not persist ChromaBridge configuration", exception);
        source.sendFailure(statusNotice("Configuration: ", "Save failed", ChatFormatting.RED));
        return 0;
    }
}
