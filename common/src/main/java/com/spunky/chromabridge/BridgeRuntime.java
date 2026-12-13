package com.spunky.chromabridge;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

public final class BridgeRuntime implements AutoCloseable {
    public record StatusSnapshot(boolean relayEnabled, boolean connected, long gatewayPing,
                                 String guildName, String channelName, int onlinePlayers, int maxPlayers) { }

    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private final BridgeConfigStore configStore;
    private final Consumer<DiscordRelay.InboundMessage> inbound;
    private final Consumer<Boolean> connectionChanged;
    private volatile DiscordRelay relay;
    private volatile String relayIdentity = "";
    private volatile List<String> lastPlayers = List.of();
    private volatile int lastMaxPlayers;
    private volatile boolean serverRunning;

    public BridgeRuntime(BridgeConfigStore configStore,
                         Consumer<DiscordRelay.InboundMessage> inbound,
                         Consumer<Boolean> connectionChanged) {
        this.configStore = Objects.requireNonNull(configStore, "configStore");
        this.inbound = Objects.requireNonNull(inbound, "inbound");
        this.connectionChanged = Objects.requireNonNull(connectionChanged, "connectionChanged");
    }

    public synchronized BridgeConfig reload() throws IOException {
        BridgeConfig config = configStore.load();
        reconcile(config);
        return config;
    }

    public synchronized BridgeConfig setEnabled(boolean enabled) throws IOException {
        BridgeConfig config = configStore.setEnabled(enabled);
        reconcile(config);
        return config;
    }

    public synchronized BridgeConfig setItemSharing(boolean enabled) throws IOException {
        return configStore.setItemSharing(enabled);
    }

    public synchronized BridgeConfig setAngleBracketChatNames(boolean enabled) throws IOException {
        return configStore.setAngleBracketChatNames(enabled);
    }

    public synchronized BridgeConfig setShowServerMessages(boolean enabled) throws IOException {
        return configStore.setShowServerMessages(enabled);
    }

    public BridgeConfig config() {
        return configStore.current();
    }

    public boolean sendPlayerMessage(String playerName, String avatarUrl, String content) {
        DiscordRelay current = relay;
        return configStore.current().enabled() && current != null
            && current.sendPlayerMessage(playerName, avatarUrl, content);
    }

    public boolean sendPlayerMessage(String playerName, UUID playerId, String content) {
        return sendPlayerMessage(playerName, playerId, content, List.of());
    }

    public boolean sendPlayerMessage(String playerName, UUID playerId, String content, List<ItemCard> cards) {
        return sendPlayerMessage(playerName, playerName, playerId, content, cards);
    }

    public boolean sendPlayerMessage(String chatName, String profileName, UUID playerId,
                                     String content, List<ItemCard> cards) {
        DiscordRelay current = relay;
        BridgeConfig config = configStore.current();
        if (!config.enabled() || current == null) {
            return false;
        }
        if (!config.enableItemSharing() && cards != null && !cards.isEmpty()
            && DiscordRelay.onlyItemLabels(content)) {
            return false;
        }
        List<ItemCard> safeCards = config.enableItemSharing() ? cards : List.of();
        return current.sendPlayerMessage(chatName, profileName, playerId, content, safeCards,
            true, config.useAngleBracketChatNames());
    }

    public boolean sendServerMessage(String content) {
        return sendPlayerMessage("Server", (String) null, content);
    }

    public boolean sendServerEvent(String title, String description, int color) {
        DiscordRelay current = relay;
        return configStore.current().enabled() && current != null
            && current.sendServerEvent(title, description, color);
    }

    public void sendPlayerEvent(String playerName, UUID playerId, String event, String description, int color) {
        DiscordRelay current = relay;
        if (configStore.current().enabled() && current != null) {
            current.sendPlayerEvent(playerName, playerId, event, description, color);
        }
    }

    public void serverStarted() {
        serverRunning = true;
        DiscordRelay current = relay;
        if (configStore.current().enabled() && current != null) {
            current.announceServerStarted();
        }
    }

    public void serverStopping() {
        serverRunning = false;
        DiscordRelay current = relay;
        if (configStore.current().enabled() && current != null) {
            current.updateDisconnectedStatusAndWait();
        }
    }

    public boolean connected() {
        DiscordRelay current = relay;
        return current != null && current.isConnected();
    }

    public StatusSnapshot statusSnapshot() {
        BridgeConfig config = configStore.current();
        DiscordRelay current = relay;
        DiscordRelay.ConnectionStatus discord = current == null
            ? new DiscordRelay.ConnectionStatus(false, -1, null, null)
            : current.connectionStatus();
        return new StatusSnapshot(config.enabled(), discord.connected(), discord.gatewayPing(),
            discord.guildName(), discord.channelName(), lastPlayers.size(), lastMaxPlayers);
    }

    public void updatePlayerStatus(List<String> playerNames, int maxPlayers) {
        lastPlayers = playerNames == null ? List.of() : List.copyOf(playerNames);
        lastMaxPlayers = maxPlayers;
        DiscordRelay current = relay;
        if (configStore.current().enabled() && current != null) {
            current.updatePlayerStatus(lastPlayers, maxPlayers);
        }
    }

    private void reconcile(BridgeConfig config) {
        String identity = config.botToken() + '\n' + config.channelId() + '\n' + config.webhookUrl() + '\n'
            + config.allowUserMentions() + '\n' + config.announceConnectionStatus() + '\n'
            + config.enablePinnedStatus() + '\n' + config.defaultLanguage() + '\n' + config.footerNote() + '\n'
            + config.messageGroupWindowSeconds();
        boolean shouldRun = config.enabled() && config.hasDiscordCredentials();
        if (!shouldRun) {
            stopRelay();
            relayIdentity = identity;
            return;
        }
        if (relay != null && identity.equals(relayIdentity)) {
            return;
        }
        stopRelay();
        try {
            relay = DiscordRelay.start(config, message -> {
                if (configStore.current().enabled()) {
                    inbound.accept(message);
                }
            }, connectionChanged);
            relay.setServerStarted(serverRunning);
            if (lastMaxPlayers > 0) {
                relay.updatePlayerStatus(lastPlayers, lastMaxPlayers);
            }
            relayIdentity = identity;
        } catch (RuntimeException exception) {
            relay = null;
            relayIdentity = "";
            LOGGER.log(System.Logger.Level.ERROR, "Could not start Discord relay", exception);
        }
    }

    private void stopRelay() {
        DiscordRelay current = relay;
        relay = null;
        if (current != null) {
            current.close();
        }
    }

    @Override
    public synchronized void close() {
        stopRelay();
    }
}
