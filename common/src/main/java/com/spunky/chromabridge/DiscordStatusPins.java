package com.spunky.chromabridge;

import java.util.List;
import java.util.regex.Pattern;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;

/** Pinned server status embed builder and pin selection/cleanup helpers for {@link DiscordRelay}. */
final class DiscordStatusPins {
    private DiscordStatusPins() {
    }

    static Message selectStatusPin(List<Message> pins, long selfUserId, String cachedId) {
        if (cachedId != null) {
            Message cached = pins.stream()
                .filter(message -> message.getId().equals(cachedId))
                .filter(message -> message.getAuthor().getIdLong() == selfUserId)
                .filter(DiscordStatusPins::isStatusMessage)
                .findFirst().orElse(null);
            if (cached != null) {
                return cached;
            }
        }
        return pins.stream()
            .filter(message -> message.getAuthor().getIdLong() == selfUserId)
            .filter(DiscordStatusPins::isStatusMessage)
            .findFirst().orElse(null);
    }

    static List<Message> duplicateStatusPins(List<Message> pins, long selfUserId, long keepId) {
        return pins.stream()
            .filter(message -> message.getIdLong() != keepId)
            .filter(message -> message.getAuthor().getIdLong() == selfUserId)
            .filter(DiscordStatusPins::isStatusMessage)
            .toList();
    }

    static List<Message> legacyBotPins(List<Message> pins, long selfUserId) {
        return pins.stream()
            .filter(message -> message.getAuthor().getIdLong() == selfUserId)
            .filter(DiscordStatusPins::isStatusMessage)
            .filter(message -> message.getEmbeds().stream()
                .noneMatch(embed -> isStatusTitle(embed.getTitle())))
            .toList();
    }

    static boolean isStatusMessage(Message message) {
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

    static MessageEmbed buildStatusEmbed(List<String> names, int maxPlayers, boolean online) {
        return buildStatusEmbed(names, maxPlayers, online, "");
    }

    static MessageEmbed buildStatusEmbed(List<String> names, int maxPlayers, boolean online, String footerNote) {
        List<String> safeNames = names == null ? List.of() : names;
        EmbedBuilder builder = new EmbedBuilder()
            .setTitle(online ? "Online [" + safeNames.size() + "/" + maxPlayers + "]"
                : "Offline [0/" + maxPlayers + "]")
            .setColor(online ? 0x57F287 : 0xED4245);
        if (online) {
            String description = safeNames.isEmpty() ? "No players online" : String.join("\n", safeNames);
            builder.setDescription(DiscordRelay.limit(description, 4000));
        } else {
            builder.setDescription("Server stopped");
        }
        DiscordRelay.setFooter(builder, footerNote);
        return builder.build();
    }
}
