package com.spunky.chromabridge.forge;

import com.spunky.chromabridge.BridgeConfig;
import com.spunky.chromabridge.BridgeRuntime;
import com.spunky.chromabridge.BridgeConfigStore;
import net.minecraftforge.eventbus.api.EventPriority;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TextColor;
import net.minecraft.ChatFormatting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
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
        if (runtime.config().enabled()) {
            ServerPlayer player = event.getPlayer();
            String content = event.getMessage();
            List<com.spunky.chromabridge.ItemCard> cards = NativeChat.cards(event.getComponent(), content, player);
            boolean unmatched = cards.isEmpty() && NativeChat.hasLabel(event.getComponent(), content);
            if (runtime.config().debugItemCards() || (unmatched && unmatchedLogs.getAndIncrement() < 5)) {
                LOGGER.log(System.Logger.Level.INFO, "Item-card {0}: {1}, cards={2}",
                    unmatched ? "unmatched label" : "debug",
                    NativeChat.describe(event.getComponent(), content, player),
                    cards.stream().map(com.spunky.chromabridge.ItemCard::title).toList());
            }
            runtime.sendPlayerMessage(NativeChat.displayName(player), player.getGameProfile().getName(),
                player.getUUID(), content, cards);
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
                        .forEach(player -> player.sendMessage(bridgeMessage(message), new java.util.UUID(0L, 0L)));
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
                    part = part.withStyle(style -> style.withHoverEvent(new net.minecraft.network.chat.HoverEvent(
                        net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                        new TextComponent("Emoji: " + segment.emojiName()))));
                }
                rendered.append(part);
            }
            current.getPlayerList().broadcastMessage(rendered, ChatType.SYSTEM, new java.util.UUID(0L, 0L));
        });
    }

    private void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("discord")
            .requires(source -> runtime.config().enableDiscordCommand())
            .executes(context -> showDiscordInvite(context.getSource())));
        event.getDispatcher().register(Commands.literal("chromabridge")
            .executes(context -> showCommandHelp(context.getSource()))
            .then(Commands.literal("status").executes(context -> showStatus(context.getSource())))
            .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                .executes(context -> setEnabled(context.getSource(), true)))
            .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                .executes(context -> setEnabled(context.getSource(), false)))
            .then(Commands.literal("viewdetails")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                    .executes(context -> setViewDetails(context.getSource(), true)))
                .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                    .executes(context -> setViewDetails(context.getSource(), false))))
            .then(Commands.literal("mdchatname").requires(source -> source.hasPermission(2))
                .then(Commands.literal("on").requires(source -> source.hasPermission(2))
                    .executes(context -> setAngleBracketChatNames(context.getSource(), true)))
                .then(Commands.literal("off").requires(source -> source.hasPermission(2))
                    .executes(context -> setAngleBracketChatNames(context.getSource(), false))))
            .then(Commands.literal("itemdump").requires(source -> source.hasPermission(2))
                .executes(context -> dumpHeldItem(context.getSource())))
            .then(Commands.literal("reload").requires(source -> source.hasPermission(2))
                .executes(context -> reload(context.getSource()))));
    }

    private int showCommandHelp(CommandSourceStack source) {
        String help = source.hasPermission(2)
            ? "Commands: /chromabridge status. Admin: on, off, viewdetails, mdchatname, itemdump, reload."
            : "Commands: /chromabridge status.";
        source.sendSuccess(bridgeMessage(help), false);
        return 1;
    }

    private int showStatus(CommandSourceStack source) {
        BridgeConfig config = runtime.config();
        BridgeRuntime.StatusSnapshot status = runtime.statusSnapshot();
        source.sendSuccess(statusMessage(config, status), false);
        return 1;
    }

    static MutableComponent statusMessage(BridgeConfig config, BridgeRuntime.StatusSnapshot status) {
        MutableComponent message = new TextComponent("[ChromaBridge] ").withStyle(ChatFormatting.AQUA);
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
        appendStatusLine(message, "Item Card Mode: ",
            config.useViewDetailsButton() ? "Details button" : "Inline", ChatFormatting.AQUA);
        appendToggleLine(message, "MD Chat Names: ", config.useAngleBracketChatNames());
        appendToggleLine(message, "Pinned Status: ", config.enablePinnedStatus());
        return message;
    }

    private int showDiscordInvite(CommandSourceStack source) {
        if (!runtime.config().enableDiscordCommand()) {
            source.sendFailure(bridgeMessage("The /discord command is disabled by the server owner."));
            return 0;
        }
        String inviteUrl = runtime.config().inviteUrl();
        if (inviteUrl == null || inviteUrl.isBlank()) {
            source.sendFailure(bridgeMessage("No Discord invite URL is configured."));
            return 0;
        }
        String safeUrl = inviteUrl.trim();
        try {
            URI invite = URI.create(safeUrl);
            if (!"https".equalsIgnoreCase(invite.getScheme()) || invite.getHost() == null) {
                throw new IllegalArgumentException("Invite URL must use HTTPS");
            }
        } catch (IllegalArgumentException exception) {
            source.sendFailure(bridgeMessage("The configured Discord invite URL is invalid."));
            return 0;
        }
        MutableComponent message = new TextComponent("[ChromaBridge] ").withStyle(ChatFormatting.AQUA);
        message.append(new TextComponent("Join the Discord server")
            .withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, safeUrl))));
        source.sendSuccess(message, false);
        return 1;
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
            source.sendSuccess(bridgeMessage("Relay " + (enabled ? "enabled" : "disabled") + "."), false);
            return 1;
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.ERROR, "Could not persist ChromaBridge relay state", exception);
            source.sendFailure(bridgeMessage("Could not save configuration."));
            return 0;
        }
    }

    private int setViewDetails(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setViewDetailsButton(enabled);
            source.sendSuccess(bridgeMessage(enabled
                ? "Item cards will use the details button." : "Item cards will be shown inline."), false);
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int setAngleBracketChatNames(CommandSourceStack source, boolean enabled) {
        try {
            runtime.setAngleBracketChatNames(enabled);
            source.sendSuccess(bridgeMessage("Angle-bracket chat names "
                + (enabled ? "enabled." : "disabled.")), false);
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int reload(CommandSourceStack source) {
        try {
            BridgeConfig config = runtime.reload();
            updatePlayerStatus();
            source.sendSuccess(bridgeMessage("Configuration reloaded; relay "
                + (config.enabled() ? "enabled." : "disabled.")), false);
            return 1;
        } catch (IOException exception) {
            return reportConfigFailure(source, exception);
        }
    }

    private int dumpHeldItem(CommandSourceStack source) {
        try {
            ServerPlayer player = source.getPlayerOrException();
            net.minecraft.world.item.ItemStack held = player.getMainHandItem();
            if (held.isEmpty()) {
                source.sendFailure(bridgeMessage("Hold the item to inspect in your main hand."));
                return 0;
            }
            for (String line : NativeChat.dump(held, player)) {
                source.sendSuccess(bridgeMessage(line), false);
                LOGGER.log(System.Logger.Level.INFO, "itemdump: {0}", line);
            }
            return 1;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException exception) {
            source.sendFailure(bridgeMessage("Only players can use this command."));
            return 0;
        }
    }

    private int reportConfigFailure(CommandSourceStack source, IOException exception) {
        LOGGER.log(System.Logger.Level.ERROR, "Could not persist ChromaBridge configuration", exception);
        source.sendFailure(bridgeMessage("Could not save configuration."));
        return 0;
    }

    private static MutableComponent bridgeMessage(String text) {
        MutableComponent message = new TextComponent("[ChromaBridge] ").withStyle(ChatFormatting.AQUA);
        message.append(new TextComponent(text).withStyle(ChatFormatting.WHITE));
        return message;
    }
}