package com.spunky.chromabridge;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.session.ReadyEvent;
import net.dv8tion.jda.api.events.session.SessionDisconnectEvent;
import net.dv8tion.jda.api.events.session.SessionRecreateEvent;
import net.dv8tion.jda.api.events.session.SessionResumeEvent;
import net.dv8tion.jda.api.events.session.ShutdownEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.requests.GatewayIntent;

public final class DiscordRelay implements AutoCloseable {
    public record InboundMessage(String author, String content, String avatarUrl, boolean webhook,
                                 List<DiscordText.Segment> segments) {
        public InboundMessage {
            segments = List.copyOf(segments == null ? List.of() : segments);
        }
    }
    public record ConnectionStatus(boolean connected, long gatewayPing, String guildName, String channelName) { }
    private record OutboundContent(String text, List<String> allowedUserIds) { }

    private static final System.Logger LOGGER = System.getLogger("ChromaBridge");
    private static final int MAX_WEBHOOK_ATTEMPTS = 4;
    private final String channelId;
    private final String webhookUrl;
    private final Consumer<InboundMessage> inbound;
    private final Consumer<Boolean> connectionChanged;
    private final boolean allowUserMentions;
    private final boolean enablePinnedStatus;
    private final String defaultLanguage;
    private final String footerNote;
    private final int messageGroupWindowSeconds;
    private final ScheduledExecutorService groupingExecutor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "chromabridge-chat-groups");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, PendingChatGroup> pendingChatGroups = new HashMap<>();
    private final Object groupingLock = new Object();
    private final ItemDetailsCache itemDetails = new ItemDetailsCache(2048, Duration.ofMinutes(30).toMillis());
    private final ConnectionCircuitBreaker connection = new ConnectionCircuitBreaker();
    private final ChannelSendQueue sendQueue = new ChannelSendQueue("primary", connection, 128);
    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(8))
        .build();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean startAnnouncementPending = new AtomicBoolean();
    private volatile boolean serverStarted;
    private volatile JDA jda;
    private volatile String statusMessageId;
    private volatile List<String> latestPlayers = List.of();
    private volatile int latestMaxPlayers;

    private DiscordRelay(String token, String channelId, String webhookUrl,
                         Consumer<InboundMessage> inbound, Consumer<Boolean> connectionChanged,
                         boolean allowUserMentions, boolean enablePinnedStatus, String defaultLanguage,
                         String footerNote, int messageGroupWindowSeconds) {
        this.channelId = channelId;
        this.webhookUrl = webhookUrl;
        this.inbound = Objects.requireNonNull(inbound, "inbound");
        this.connectionChanged = Objects.requireNonNull(connectionChanged, "connectionChanged");
        this.allowUserMentions = allowUserMentions;
        this.enablePinnedStatus = enablePinnedStatus;
        this.defaultLanguage = defaultLanguage;
        this.footerNote = footerNote == null ? "" : MentionSanitizer.sanitize(footerNote).trim();
        this.messageGroupWindowSeconds = Math.max(0, Math.min(messageGroupWindowSeconds, 30));
        this.jda = JDABuilder.createDefault(token, GatewayIntent.GUILD_MESSAGES,
            GatewayIntent.MESSAGE_CONTENT, GatewayIntent.GUILD_MEMBERS)
            .addEventListeners(new GatewayListener())
            .build();
    }

    public static DiscordRelay start(BridgeConfig config, Consumer<InboundMessage> inbound,
                                     Consumer<Boolean> connectionChanged) {
        Objects.requireNonNull(config, "config");
        if (!config.hasDiscordCredentials()) {
            throw new IllegalArgumentException("Discord bot token and channel ID are required");
        }
        return new DiscordRelay(config.botToken().trim(), config.channelId().trim(),
            config.webhookUrl().trim(), inbound, connectionChanged,
            config.allowUserMentions(), config.enablePinnedStatus(), config.defaultLanguage(), config.footerNote(),
            config.messageGroupWindowSeconds());
    }

    public boolean sendPlayerMessage(String playerName, String avatarUrl, String content) {
        return sendPlayerMessage(playerName, playerName,
            java.util.concurrent.CompletableFuture.completedFuture(avatarUrl), content, List.of(), false);
    }

    public boolean sendPlayerMessage(String playerName, UUID playerId, String content) {
        return sendPlayerMessage(playerName, playerName, MojangAvatarCache.resolve(playerId, playerName),
            content, List.of(), false);
    }

    public boolean sendPlayerMessage(String playerName, UUID playerId, String content,
                                     List<ItemCard> cards, boolean detailsButton) {
        return sendPlayerMessage(playerName, playerName, playerId, content, cards, detailsButton);
    }

    public boolean sendPlayerMessage(String chatName, String profileName, UUID playerId, String content,
                                     List<ItemCard> cards, boolean detailsButton) {
        return sendPlayerMessage(chatName, profileName, playerId, content, cards, detailsButton, false);
    }

    public boolean sendPlayerMessage(String chatName, String profileName, UUID playerId, String content,
                                     List<ItemCard> cards, boolean detailsButton, boolean angleBracketChatName) {
        return sendPlayerMessage(chatName, profileName, MojangAvatarCache.resolve(playerId, profileName),
            content, cards, detailsButton, angleBracketChatName);
    }

    private boolean sendPlayerMessage(String playerName, String cardAuthor, CompletionStage<String> avatarUrl,
                                     String content,
                                      List<ItemCard> cards, boolean detailsButton) {
        return sendPlayerMessage(playerName, cardAuthor, avatarUrl, content, cards, detailsButton, false);
    }

    private boolean sendPlayerMessage(String playerName, String cardAuthor, CompletionStage<String> avatarUrl,
                                      String content, List<ItemCard> cards, boolean detailsButton,
                                      boolean angleBracketChatName) {
        if (closed.get() || !connection.canRelay() || content == null || content.isBlank()) {
            return false;
        }
        String safeName = limit(MentionSanitizer.sanitize(
            playerName == null || playerName.isBlank() ? "Server" : playerName), 80);
        String safeCardAuthor = limit(cardAuthor == null || cardAuthor.isBlank() ? "Player" : cardAuthor, 80);
        OutboundContent translated = translatePlayerOutbound(content);
        String safeContent = limit(translated.text(), 1900);
        List<ItemCard> safeCards = cards == null ? List.of() : List.copyOf(cards);
        if (messageGroupWindowSeconds > 0) {
            return enqueueGroupedChat(safeName, safeCardAuthor, avatarUrl, safeContent, safeCards, detailsButton,
                angleBracketChatName, translated.allowedUserIds());
        }
        return deliverPlayerMessage(safeName, safeCardAuthor, avatarUrl, safeContent, safeCards,
            detailsButton, angleBracketChatName, translated.allowedUserIds());
    }

    private boolean enqueueGroupedChat(String playerName, String cardAuthor, CompletionStage<String> avatarUrl, String content,
                                       List<ItemCard> cards, boolean detailsButton, boolean angleBracketChatName,
                                       List<String> allowedUserIds) {
        String key = playerName.toLowerCase(Locale.ROOT);
        synchronized (groupingLock) {
            PendingChatGroup group = pendingChatGroups.computeIfAbsent(key,
                ignored -> new PendingChatGroup(playerName, cardAuthor, avatarUrl, detailsButton, angleBracketChatName));
            group.contents.add(content);
            group.cards.addAll(cards);
            group.detailsButton |= detailsButton;
            group.angleBracketChatName = angleBracketChatName;
            group.allowedUserIds.addAll(allowedUserIds);
            if (group.flushTask != null) {
                group.flushTask.cancel(false);
            }
            group.flushTask = groupingExecutor.schedule(() -> flushGroupedChat(key),
                messageGroupWindowSeconds, TimeUnit.SECONDS);
        }
        return true;
    }

    private void flushGroupedChat(String key) {
        PendingChatGroup group;
        synchronized (groupingLock) {
            group = pendingChatGroups.remove(key);
        }
        if (group != null) {
            deliverPlayerMessage(group.playerName, group.cardAuthor, group.avatarUrl,
                formatGroupedChat(group.contents), group.cards, group.detailsButton, group.angleBracketChatName,
                List.copyOf(group.allowedUserIds));
        }
    }

    static String formatGroupedChat(List<String> messages) {
        return limit(String.join("\n", messages), 1900);
    }

    private void flushPendingChats() {
        List<String> keys;
        synchronized (groupingLock) {
            keys = List.copyOf(pendingChatGroups.keySet());
        }
        keys.forEach(this::flushGroupedChat);
    }

    private boolean deliverPlayerMessage(String safeName, String cardAuthor, CompletionStage<String> avatarUrl,
                                         String safeContent,
                                         List<ItemCard> safeCards, boolean detailsButton,
                                         boolean angleBracketChatName, List<String> allowedUserIds) {
        boolean cardMessages = detailsButton && !safeCards.isEmpty();
        boolean inlineCards = !detailsButton && !safeCards.isEmpty();
        // A card embed already shows the player and item, so a bare "[Item]" line would only duplicate it.
        boolean sendText = !((cardMessages || inlineCards) && onlyItemLabels(safeContent));
        String outgoing = appendFooter(safeContent, footerNote, 1900);
        return sendQueue.submit(() -> {
            if (sendText) {
                deliverText(safeName, avatarUrl, outgoing, angleBracketChatName, allowedUserIds);
            }
            if (cardMessages) {
                deliverCards(cardAuthor, avatarUrl, safeCards);
            } else if (inlineCards) {
                deliverInlineCards(cardAuthor, avatarUrl, safeCards);
            }
        });
    }

    private void deliverText(String safeName, CompletionStage<String> avatarUrl, String outgoing,
                             boolean angleBracketChatName, List<String> allowedUserIds) {
        try {
            if (!webhookUrl.isBlank()) {
                String resolvedAvatar = avatarUrl.toCompletableFuture().get(4, TimeUnit.SECONDS);
                sendWebhook("Minecraft", resolvedAvatar,
                    formatPlayerChat(safeName, outgoing, angleBracketChatName), allowedUserIds);
            } else {
                TextChannel channel = requireChannel();
                java.util.Set<Message.MentionType> allowedMentions = allowUserMentions && allowedUserIds != null
                    && !allowedUserIds.isEmpty()
                    ? EnumSet.of(Message.MentionType.USER) : EnumSet.noneOf(Message.MentionType.class);
                channel.sendMessage(formatPlayerChat(safeName, outgoing, angleBracketChatName))
                    .setAllowedMentions(allowedMentions)
                    .submit().join();
            }
        } catch (RuntimeException | IOException | InterruptedException | java.util.concurrent.ExecutionException exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            markDisconnected();
            LOGGER.log(System.Logger.Level.WARNING, "Discord message delivery failed", exception);
        } catch (TimeoutException exception) {
            try {
                sendWebhook("Minecraft", null, formatPlayerChat(safeName, outgoing, angleBracketChatName),
                    allowedUserIds);
            } catch (IOException | InterruptedException sendException) {
                if (sendException instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                markDisconnected();
                LOGGER.log(System.Logger.Level.WARNING, "Discord message delivery failed", sendException);
            }
        }
    }

    static String formatPlayerChat(String displayName, String content, boolean angleBracketChatName) {
        String safeName = displayName == null ? "" : displayName;
        String safeContent = content == null ? "" : content;
        if (angleBracketChatName) {
            int longestRun = longestBacktickRun(safeName);
            String delimiter = "`".repeat(longestRun + 1);
            return delimiter + "[" + safeName + "]" + delimiter + " " + safeContent;
        }
        return escapeMarkdown(safeName) + ": " + safeContent;
    }

    private static int longestBacktickRun(String value) {
        int longest = 0;
        int current = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '`') {
                longest = Math.max(longest, ++current);
            } else {
                current = 0;
            }
        }
        return longest;
    }

    private void deliverCards(String safeName, CompletionStage<String> avatarUrl, List<ItemCard> cards) {
        String avatar = null;
        try {
            avatar = avatarUrl.toCompletableFuture().get(4, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | TimeoutException ignored) {
            // The card is still sent, just without the head icon.
        }
        for (ItemCard card : cards) {
            try {
                sendCard(requireChannel(), safeName, avatar, card);
            } catch (RuntimeException exception) {
                LOGGER.log(System.Logger.Level.WARNING,
                    "Discord item card for \"" + card.title() + "\" could not be sent; posting the inline card instead",
                    exception);
                try {
                    for (String block : inlineCardBlocks(card, 1800)) {
                        requireChannel().sendMessage("**" + escapeMarkdown(safeName) + "**: " + block)
                            .setAllowedMentions(List.of()).submit().join();
                    }
                } catch (RuntimeException fallbackFailure) {
                    LOGGER.log(System.Logger.Level.WARNING, "Discord inline item card fallback failed", fallbackFailure);
                }
            }
        }
    }

    static String inlineCard(ItemCard card, int maximumLength) {
        return inlineCardBlocks(card, maximumLength).get(0);
    }

    static List<String> inlineCardBlocks(ItemCard card, int maximumLength) {
        String body = card.ansiDetails().isBlank()
            ? AnsiText.colorize(card.inlineText(), card.rarityRgb()) : card.ansiDetails();
        return AnsiText.codeBlocks(body, maximumLength);
    }

    static List<String> ephemeralCardBlocks(ItemCard card, int maximumLength) {
        String body = card.ansiDetails().isBlank()
            ? AnsiText.colorize(card.details(), 0x555555) : card.ansiDetails();
        return AnsiText.codeBlocks(body, maximumLength);
    }

    static boolean onlyItemLabels(String content) {
        return content != null && content.replaceAll("\\[[^\\]]{1,96}\\]", "").isBlank();
    }

    private void sendCard(TextChannel channel, String author, String avatarUrl, ItemCard card) {
        String key = itemDetails.store(card);
        channel.sendMessageEmbeds(buildItemEmbed(author, avatarUrl, card, footerNote))
            .setComponents(ActionRow.of(detailsButton(key)))
            .setAllowedMentions(List.of())
            .submit().join();
    }

    private void deliverInlineCards(String author, CompletionStage<String> avatarUrl, List<ItemCard> cards) {
        String avatar = null;
        try {
            avatar = avatarUrl.toCompletableFuture().get(4, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | TimeoutException ignored) {
            // The card is still sent without a player head icon.
        }
        TextChannel channel = requireChannel();
        for (ItemCard card : cards) {
            List<String> blocks = inlineCardBlocks(card, 3500);
            for (int index = 0; index < blocks.size(); index++) {
                EmbedBuilder embed = new EmbedBuilder()
                    .setTitle(nonBlank(limit(card.title(), 200), "Unknown item") + " • "
                        + nonBlank(limit(card.rarityName(), 48), "Common"))
                    .setDescription(blocks.get(index))
                    .setColor(AnsiText.visibleEmbedColor(card.rarityRgb()));
                setFooter(embed, index == blocks.size() - 1 ? footerNote : "");
                String safeAuthor = nonBlank(limit(author, 256), "Player");
                if (index == 0 && avatar != null && avatar.startsWith("https://") && avatar.length() <= 2048) {
                    embed.setAuthor(safeAuthor, null, avatar);
                } else {
                    embed.setAuthor(safeAuthor);
                }
                channel.sendMessageEmbeds(embed.build()).setAllowedMentions(List.of()).submit().join();
            }
        }
    }

    static Button detailsButton(String key) {
        return Button.primary("chromabridge:details:" + key, "View details");
    }

    static net.dv8tion.jda.api.entities.MessageEmbed buildItemEmbed(String author, String avatarUrl, ItemCard card) {
        return buildItemEmbed(author, avatarUrl, card, "");
    }

    static net.dv8tion.jda.api.entities.MessageEmbed buildItemEmbed(
        String author, String avatarUrl, ItemCard card, String footerNote
    ) {
        EmbedBuilder embed = new EmbedBuilder()
            .setTitle(nonBlank(limit(card.title(), 200), "Unknown item") + " • "
                + nonBlank(limit(card.rarityName(), 48), "Common"))
            .setColor(AnsiText.visibleEmbedColor(card.rarityRgb()));
        setFooter(embed, footerNote);
        String name = nonBlank(limit(author, 256), "Player");
        if (avatarUrl != null && avatarUrl.startsWith("https://") && avatarUrl.length() <= 2048) {
            embed.setAuthor(name, null, avatarUrl);
        } else {
            embed.setAuthor(name);
        }
        return embed.build();
    }

    private static String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public boolean isConnected() {
        return connection.canRelay();
    }

    public ConnectionStatus connectionStatus() {
        JDA current = jda;
        boolean connected = isConnected();
        TextChannel channel = current == null ? null : current.getTextChannelById(channelId);
        String guildName = channel == null ? null : channel.getGuild().getName();
        String resolvedChannelName = channel == null ? null : channel.getName();
        long gatewayPing = current == null || !connected ? -1 : current.getGatewayPing();
        return new ConnectionStatus(connected, gatewayPing, guildName, resolvedChannelName);
    }

    public long droppedMessages() {
        return sendQueue.droppedCount();
    }

    public void updatePlayerStatus(List<String> playerNames, int maxPlayers) {
        latestPlayers = playerNames == null ? List.of()
            : playerNames.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        latestMaxPlayers = statusMaximum(maxPlayers, latestPlayers.size());
        updatePresence(true);
        if (enablePinnedStatus && !closed.get() && connection.canRelay()) {
            sendQueue.submit(() -> updateStatusNow(latestPlayers, latestMaxPlayers, true));
        }
    }

    public void updateDisconnectedStatusAndWait() {
        setServerStarted(false);
        flushPendingChats();
        if (closed.get()) {
            updatePresence(false);
            return;
        }
        if (!connection.canRelay()) {
            updatePresence(false);
            return;
        }
        CountDownLatch finished = new CountDownLatch(1);
        boolean accepted = sendQueue.submit(() -> {
            try {
                try {
                    sendLifecycleEvent("Server stopped", 0xED4245);
                } catch (RuntimeException exception) {
                    LOGGER.log(System.Logger.Level.WARNING, "Discord shutdown announcement failed", exception);
                }
                if (enablePinnedStatus) {
                    updateStatusNow(latestPlayers, latestMaxPlayers, false);
                }
                updatePresence(false);
            } finally {
                finished.countDown();
            }
        });
        if (!accepted) {
            updatePresence(false);
            LOGGER.log(System.Logger.Level.WARNING, "Discord shutdown work was rejected by the send queue");
            return;
        }
        try {
            finished.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void sendLifecycleEvent(String title, int color) {
        EmbedBuilder embed = new EmbedBuilder().setTitle(title).setColor(color);
        setFooter(embed, footerNote);
        requireChannel().sendMessageEmbeds(embed.build())
            .setAllowedMentions(List.of()).submit().join();
    }

    private void updateStatusNow(List<String> names, int maxPlayers, boolean online) {
        try {
            TextChannel channel = requireChannel();
            List<String> visibleNames = names.stream().map(name -> limit(name, 64)).toList();
            net.dv8tion.jda.api.entities.MessageEmbed embed = buildStatusEmbed(
                visibleNames, maxPlayers, online, footerNote);
            List<net.dv8tion.jda.api.entities.Message> pins = channel.retrievePinnedMessages().complete();
            long selfUserId = jda.getSelfUser().getIdLong();
            List<net.dv8tion.jda.api.entities.Message> legacyPins = legacyBotPins(pins, selfUserId);
            legacyPins.forEach(message -> message.unpin().complete());
            List<String> legacyPinIds = legacyPins.stream()
                .map(net.dv8tion.jda.api.entities.Message::getId).toList();
            List<net.dv8tion.jda.api.entities.Message> currentPins = pins.stream()
                .filter(message -> !legacyPinIds.contains(message.getId())).toList();
            net.dv8tion.jda.api.entities.Message existing = findPinnedStatus(currentPins);
            if (existing == null) {
                existing = channel.sendMessageEmbeds(embed).setAllowedMentions(List.of()).submit().join();
                statusMessageId = existing.getId();
                try {
                    existing.pin().complete();
                } catch (RuntimeException pinFailure) {
                    statusMessageId = null;
                    try {
                        existing.delete().complete();
                    } catch (RuntimeException deleteFailure) {
                        pinFailure.addSuppressed(deleteFailure);
                    }
                    throw pinFailure;
                }
            } else {
                statusMessageId = existing.getId();
                if (existing.getAuthor().getIdLong() != selfUserId) {
                    statusMessageId = null;
                    return;
                }
                existing.editMessageEmbeds(embed).setContent("").complete();
            }
            long statusId = existing.getIdLong();
            duplicateStatusPins(currentPins, selfUserId, statusId)
                .forEach(message -> message.unpin().complete());
            String topic = channel.getTopic();
            if (topic != null && topic.matches("(?s).*\\[players(?::\\d+)?\\].*")) {
                channel.getManager().setTopic(topic.replaceAll("\\[players(?::\\d+)?\\]", "[players:" + names.size() + "]")).queue();
            }
        } catch (RuntimeException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not update pinned player status", exception);
        }
    }

    private net.dv8tion.jda.api.entities.Message findPinnedStatus(List<net.dv8tion.jda.api.entities.Message> pins) {
        long selfUserId = jda.getSelfUser().getIdLong();
        net.dv8tion.jda.api.entities.Message selected = selectStatusPin(pins, selfUserId, statusMessageId);
        if (selected == null) {
            statusMessageId = null;
        }
        return selected;
    }

    /** The cached pin if it is still a bot-owned status pin, otherwise the first bot-owned status pin. */
    static net.dv8tion.jda.api.entities.Message selectStatusPin(
        List<net.dv8tion.jda.api.entities.Message> pins, long selfUserId, String cachedId
    ) {
        if (cachedId != null) {
            net.dv8tion.jda.api.entities.Message cached = pins.stream()
                .filter(message -> message.getId().equals(cachedId))
                .filter(message -> message.getAuthor().getIdLong() == selfUserId)
                .filter(DiscordRelay::isStatusMessage)
                .findFirst().orElse(null);
            if (cached != null) {
                return cached;
            }
        }
        return pins.stream()
            .filter(message -> message.getAuthor().getIdLong() == selfUserId)
            .filter(DiscordRelay::isStatusMessage)
            .findFirst().orElse(null);
    }

    /** Extra bot-owned status pins to unpin; pins authored by anyone else are never touched. */
    static List<net.dv8tion.jda.api.entities.Message> duplicateStatusPins(
        List<net.dv8tion.jda.api.entities.Message> pins, long selfUserId, long keepId
    ) {
        return pins.stream()
            .filter(message -> message.getIdLong() != keepId)
            .filter(message -> message.getAuthor().getIdLong() == selfUserId)
            .filter(DiscordRelay::isStatusMessage)
            .toList();
    }

    /** Bot-owned embeds with pre-modern status titles are retired before a fresh status pin is selected. */
    static List<net.dv8tion.jda.api.entities.Message> legacyBotPins(
        List<net.dv8tion.jda.api.entities.Message> pins, long selfUserId
    ) {
        return pins.stream()
            .filter(message -> message.getAuthor().getIdLong() == selfUserId)
            .filter(message -> message.getEmbeds().stream()
                .anyMatch(embed -> !isStatusTitle(embed.getTitle())))
            .toList();
    }

    static boolean isStatusMessage(net.dv8tion.jda.api.entities.Message message) {
        return message.getEmbeds().stream().anyMatch(embed -> {
            String description = embed.getDescription();
            return isStatusTitle(embed.getTitle())
                || (description != null && (description.startsWith("Online players:")
                    || description.equals("No players are online.")));
        }) || isLegacyStatusContent(message.getContentRaw());
    }

    static boolean isStatusTitle(String title) {
        return title != null && (title.startsWith("Online [") || title.startsWith("Offline ["));
    }

    private static boolean isLegacyStatusContent(String content) {
        if (content == null || content.isBlank()) {
            return false;
        }
        for (String locale : BridgeTranslations.supportedLocales()) {
            String marker = "__CHROMABRIDGE_COUNT__";
            String localized = BridgeTranslations.text(locale, locale, "players_online", marker);
            int position = localized.indexOf(marker);
            if (position < 0) {
                continue;
            }
            String expression = "(?s)^\\*\\*" + Pattern.quote(localized.substring(0, position))
                + "[\\p{N},.\\u00A0 ]+" + Pattern.quote(localized.substring(position + marker.length()))
                + "\\*\\*\\n.*";
            if (Pattern.matches(expression, content)) {
                return true;
            }
        }
        return false;
    }

    public boolean sendServerEvent(String title, String description, int color) {
        if (closed.get() || !connection.canRelay()) {
            return false;
        }
        String safeTitle = limit(MentionSanitizer.sanitize(title), 200);
        String safeDescription = limit(MentionSanitizer.sanitize(translateOutbound(description)), 4000);
        return sendQueue.submit(() -> {
            try {
                EmbedBuilder embed = new EmbedBuilder().setTitle(safeTitle).setColor(color & 0xFFFFFF);
                if (!safeDescription.isBlank()) {
                    embed.setDescription(safeDescription);
                }
                setFooter(embed, footerNote);
                requireChannel().sendMessageEmbeds(embed.build())
                    .setAllowedMentions(List.of()).submit().join();
            } catch (RuntimeException exception) {
                markDisconnected();
                LOGGER.log(System.Logger.Level.WARNING, "Discord event delivery failed", exception);
            }
        });
    }

    public void announceServerStarted() {
        if (closed.get()) {
            return;
        }
        setServerStarted(true);
        startAnnouncementPending.set(true);
        flushStartAnnouncement();
    }

    public void setServerStarted(boolean started) {
        serverStarted = started;
        updatePresence(started);
    }

    private void flushStartAnnouncement() {
        if (connection.canRelay() && startAnnouncementPending.compareAndSet(true, false)) {
            sendServerEvent("Server started", "", 0x57F287);
        }
    }

    public void sendPlayerEvent(String playerName, UUID playerId, String event, String description, int color) {
        if (closed.get() || !connection.canRelay()) {
            return;
        }
        String safeName = limit(MentionSanitizer.sanitize(playerName), 80);
        String safeDescription = limit(MentionSanitizer.sanitize(translateOutbound(description)), 4000);
        CompletionStage<String> avatarUrl = MojangAvatarCache.resolve(playerId, playerName);
        sendQueue.submit(() -> {
            String avatar = null;
            try {
                avatar = avatarUrl.toCompletableFuture().get(4, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException | TimeoutException ignored) {
                // Continue with the event text when the profile service is unavailable.
            }
            net.dv8tion.jda.api.entities.MessageEmbed embed = buildPlayerEventEmbed(
                safeName, event, avatar, safeDescription, color, footerNote);
            try {
                requireChannel().sendMessageEmbeds(embed).setAllowedMentions(List.of()).submit().join();
            } catch (RuntimeException exception) {
                LOGGER.log(System.Logger.Level.WARNING, "Discord player event delivery failed", exception);
            }
        });
    }

    static net.dv8tion.jda.api.entities.MessageEmbed buildStatusEmbed(List<String> names, int maxPlayers, boolean online) {
        return buildStatusEmbed(names, maxPlayers, online, "");
    }

    static net.dv8tion.jda.api.entities.MessageEmbed buildStatusEmbed(
        List<String> names, int maxPlayers, boolean online, String footerNote
    ) {
        List<String> safeNames = names == null ? List.of() : names;
        EmbedBuilder builder = new EmbedBuilder()
            .setTitle(online ? "Online [" + safeNames.size() + "/" + maxPlayers + "]"
                : "Offline [0/" + maxPlayers + "]")
            .setColor(online ? 0x57F287 : 0xED4245);
        if (online) {
            String description = safeNames.isEmpty() ? "No players online" : String.join("\n", safeNames);
            builder.setDescription(limit(description, 4000));
        } else {
            builder.setDescription("Server stopped");
        }
        setFooter(builder, footerNote);
        return builder.build();
    }

    static String appendFooter(String content, String footerNote, int maximumLength) {
        String safeContent = content == null ? "" : content;
        if (footerNote == null || footerNote.isBlank() || maximumLength < 1) {
            return limit(safeContent, Math.max(0, maximumLength));
        }
        String safeFooter = limit(footerNote.trim(), Math.min(512, maximumLength));
        String separator = !safeContent.isBlank() && maximumLength - safeFooter.length() >= 2 ? "\n\n" : "";
        int contentLimit = Math.max(0, maximumLength - separator.length() - safeFooter.length());
        return limit(safeContent, contentLimit) + separator + safeFooter;
    }

    private static void setFooter(EmbedBuilder embed, String footerNote) {
        if (footerNote != null && !footerNote.isBlank()) {
            embed.setFooter(limit(footerNote.trim(), 512));
        }
    }

    static String presenceText(List<String> players, int maxPlayers) {
        return "Online [" + players.size() + "/" + maxPlayers + "]";
    }

    static int statusMaximum(int maxPlayers, int online) {
        return Math.max(maxPlayers, online);
    }

    private void updatePresence(boolean online) {
        JDA current = jda;
        if (current == null) {
            return;
        }
        if (online && serverStarted) {
            current.getPresence().setActivity(Activity.customStatus(
                presenceText(latestPlayers, latestMaxPlayers)));
        } else {
            current.getPresence().setActivity(null);
        }
    }

    static net.dv8tion.jda.api.entities.MessageEmbed buildPlayerEventEmbed(
        String playerName, String event, String avatarUrl, String description, int color
    ) {
        return buildPlayerEventEmbed(playerName, event, avatarUrl, description, color, "");
    }

    static net.dv8tion.jda.api.entities.MessageEmbed buildPlayerEventEmbed(
        String playerName, String event, String avatarUrl, String description, int color, String footerNote
    ) {
        EmbedBuilder embed = new EmbedBuilder().setColor(color & 0xFFFFFF);
        boolean lifecycle = event.equals("join") || event.equals("leave");
        String author = playerName;
        if (event.equals("join")) {
            author += " joined the game";
        } else if (event.equals("leave")) {
            author += " left the game";
        }
        if (avatarUrl == null || avatarUrl.isBlank()) {
            embed.setAuthor(author);
        } else {
            embed.setAuthor(author, null, avatarUrl);
        }
        if (!lifecycle && description != null && !description.isBlank()) {
            embed.setDescription(description);
        }
        setFooter(embed, footerNote);
        return embed.build();
    }

    private TextChannel requireChannel() {
        JDA current = jda;
        TextChannel channel = current == null ? null : current.getTextChannelById(channelId);
        if (channel == null) {
            throw new IllegalStateException("Configured Discord channel is unavailable to the bot");
        }
        return channel;
    }

    private void sendWebhook(String username, String avatarUrl, String content)
        throws IOException, InterruptedException {
        sendWebhook(username, avatarUrl, content, List.of());
    }

    private void sendWebhook(String username, String avatarUrl, String content, List<String> allowedUserIds)
        throws IOException, InterruptedException {
        URI webhookUri = URI.create(webhookUrl);
        String host = webhookUri.getHost();
        if (!"https".equalsIgnoreCase(webhookUri.getScheme()) || host == null
            || !(host.equalsIgnoreCase("discord.com") || host.equalsIgnoreCase("discordapp.com"))
            || !webhookUri.getPath().startsWith("/api/webhooks/")) {
            throw new IOException("Webhook URL must use the official Discord API host");
        }
        StringBuilder json = new StringBuilder("{\"content\":\"")
            .append(jsonEscape(content)).append("\",\"username\":\"")
            .append(jsonEscape(username)).append("\",\"allowed_mentions\":")
            .append(allowedMentionsJson(allowedUserIds));
        if (avatarUrl != null && avatarUrl.startsWith("https://")) {
            json.append(",\"avatar_url\":\"").append(jsonEscape(avatarUrl)).append('"');
        }
        json.append('}');

        for (int attempt = 0; attempt < MAX_WEBHOOK_ATTEMPTS; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(webhookUrl))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(json.toString(), StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return;
            }
            if (response.statusCode() == 429 && attempt + 1 < MAX_WEBHOOK_ATTEMPTS) {
                long delay = retryDelayMillis(response);
                Thread.sleep(Math.min(delay, 30_000));
                continue;
            }
            throw new IOException("Discord webhook returned HTTP " + response.statusCode());
        }
        throw new IOException("Discord webhook retry limit reached");
    }

    static String allowedMentionsJson(List<String> allowedUserIds) {
        List<String> safeUserIds = allowedUserIds == null ? List.of() : allowedUserIds.stream()
            .filter(id -> id != null && id.matches("\\d{5,24}")).distinct().toList();
        StringBuilder json = new StringBuilder("{\"parse\":[]");
        if (!safeUserIds.isEmpty()) {
            json.append(",\"users\":[");
            for (int index = 0; index < safeUserIds.size(); index++) {
                if (index > 0) {
                    json.append(',');
                }
                json.append('"').append(jsonEscape(safeUserIds.get(index))).append('"');
            }
            json.append(']');
        }
        return json.append('}').toString();
    }

    private static long retryDelayMillis(HttpResponse<?> response) {
        try {
            return response.headers().firstValue("Retry-After")
                .map(value -> (long) (Double.parseDouble(value) * 1000))
                .filter(value -> value > 0)
                .orElse(1000L);
        } catch (NumberFormatException exception) {
            return 1000L;
        }
    }

    private void markConnected() {
        sendQueue.discardPending();
        updatePresence(true);
        if (connection.markConnected()) {
            connectionChanged.accept(true);
        }
    }

    private void markDisconnected() {
        sendQueue.discardPending();
        updatePresence(false);
        if (connection.markDisconnected()) {
            connectionChanged.accept(false);
        }
    }

    private static String limit(String value, int maximum) {
        String normalized = value == null ? "" : value.replace('\u0000', ' ').trim();
        return normalized.length() <= maximum ? normalized : normalized.substring(0, maximum);
    }

    private static final class PendingChatGroup {
        private final String playerName;
        private final String cardAuthor;
        private final CompletionStage<String> avatarUrl;
        private final List<String> contents = new ArrayList<>();
        private final List<ItemCard> cards = new ArrayList<>();
        private boolean detailsButton;
        private boolean angleBracketChatName;
        private final java.util.Set<String> allowedUserIds = new java.util.LinkedHashSet<>();
        private ScheduledFuture<?> flushTask;

        private PendingChatGroup(String playerName, String cardAuthor,
                     CompletionStage<String> avatarUrl, boolean detailsButton,
                     boolean angleBracketChatName) {
            this.playerName = playerName;
            this.cardAuthor = cardAuthor;
            this.avatarUrl = avatarUrl;
            this.detailsButton = detailsButton;
            this.angleBracketChatName = angleBracketChatName;
        }
    }

    private String translateOutbound(String content) {
        String translated = MentionSanitizer.sanitize(content);
        JDA current = jda;
        TextChannel channel = current == null ? null : current.getTextChannelById(channelId);
        if (channel == null) {
            return DiscordText.toDiscordUnicode(translated);
        }
        return DiscordText.toDiscordUnicode(DiscordText.replaceCustomAliases(translated, customEmojis(channel)));
    }

    private OutboundContent translatePlayerOutbound(String content) {
        String safe = MentionSanitizer.sanitize(content);
        JDA current = jda;
        TextChannel channel = current == null ? null : current.getTextChannelById(channelId);
        SafeMentionResolver.Result mentions = new SafeMentionResolver.Result(safe, List.of());
        if (allowUserMentions && channel != null) {
            var guild = channel.getGuild();
            List<SafeMentionResolver.Member> members = guild.getMembers().stream().map(member -> {
                var user = member.getUser();
                List<String> names = java.util.stream.Stream.of(
                    member.getEffectiveName(), user.getGlobalName(), user.getName())
                    .filter(name -> name != null && !name.isBlank()).distinct().toList();
                return new SafeMentionResolver.Member(member.getId(), names);
            }).toList();
            List<String> roleNames = guild.getRoles().stream().map(role -> role.getName()).toList();
            mentions = SafeMentionResolver.resolve(safe, members, roleNames);
        }
        String translated = channel == null ? mentions.content()
            : DiscordText.replaceCustomAliases(mentions.content(), customEmojis(channel));
        return new OutboundContent(DiscordText.toDiscordUnicode(translated), mentions.allowedUserIds());
    }

    private static List<DiscordText.CustomEmoji> customEmojis(TextChannel channel) {
        return channel.getGuild().getEmojis().stream()
            .map(emoji -> new DiscordText.CustomEmoji(emoji.getName(), emoji.getId(), emoji.isAnimated()))
            .toList();
    }

    private static String escapeMarkdown(String value) {
        return value.replace("\\", "\\\\").replace("*", "\\*").replace("_", "\\_")
            .replace("`", "\\`").replace("~", "\\~");
    }

    private static String jsonEscape(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> escaped.append("\\\"");
                case '\\' -> escaped.append("\\\\");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.toString();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            groupingExecutor.shutdownNow();
            sendQueue.close();
            JDA current = jda;
            jda = null;
            if (current != null) {
                current.shutdownNow();
            }
            markDisconnected();
        }
    }

    private final class GatewayListener extends ListenerAdapter {
        @Override
        public void onReady(ReadyEvent event) {
            markConnected();
            updatePlayerStatus(latestPlayers, latestMaxPlayers);
            flushStartAnnouncement();
        }

        @Override
        public void onSessionResume(SessionResumeEvent event) {
            markConnected();
            updatePlayerStatus(latestPlayers, latestMaxPlayers);
            flushStartAnnouncement();
        }

        @Override
        public void onSessionRecreate(SessionRecreateEvent event) {
            markConnected();
            updatePlayerStatus(latestPlayers, latestMaxPlayers);
            flushStartAnnouncement();
        }

        @Override
        public void onSessionDisconnect(SessionDisconnectEvent event) {
            markDisconnected();
        }

        @Override
        public void onShutdown(ShutdownEvent event) {
            markDisconnected();
        }

        @Override
        public void onMessageReceived(net.dv8tion.jda.api.events.message.MessageReceivedEvent event) {
            if (closed.get() || event.getAuthor().isBot() || event.isWebhookMessage()) {
                return;
            }
            String avatar = event.getAuthor().getEffectiveAvatarUrl();
            if (!event.getChannel().getId().equals(channelId)) {
                return;
            }
            List<DiscordText.Segment> segments = DiscordText.fromDiscord(event.getMessage().getContentDisplay());
            String content = DiscordText.plainText(segments);
            inbound.accept(new InboundMessage(event.getAuthor().getEffectiveName(), content, avatar, false, segments));
        }

        @Override
        public void onButtonInteraction(ButtonInteractionEvent event) {
            String id = event.getComponentId();
            String prefix = "chromabridge:details:";
            if (!id.startsWith(prefix)) {
                return;
            }
            ItemCard card = itemDetails.get(id.substring(prefix.length())).orElse(null);
            if (card == null) {
                event.reply("These item details have expired. Ask the player to share the item again.")
                    .setEphemeral(true).queue();
                return;
            }
            List<String> tooltips = new ArrayList<>(ephemeralCardBlocks(card, 1800));
            int last = tooltips.size() - 1;
            tooltips.set(last, appendFooter(tooltips.get(last), footerNote, 1900));
            event.reply(tooltips.get(0)).setEphemeral(true).queue(hook -> {
                for (int index = 1; index < tooltips.size(); index++) {
                    hook.sendMessage(tooltips.get(index)).setEphemeral(true).queue();
                }
            });
        }
    }
}