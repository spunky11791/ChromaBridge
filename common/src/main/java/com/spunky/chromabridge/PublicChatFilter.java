package com.spunky.chromabridge;

import java.util.List;
import java.util.Locale;

/** Filters out party, team, guild, colony, staff, and whisper messages across loaders. */
public final class PublicChatFilter {
    private static final List<String> BLOCKED_TRANSLATION_PREFIXES = List.of(
        "chat.type.team.",
        "commands.message.display.",
        "ftbteams.",
        "com.minecolonies.coremod.chat.",
        "minecolonies.chat.",
        "towntalk."
    );

    private static final List<String> BLOCKED_CHANNEL_TAGS = List.of(
        "[party]",
        "[team]",
        "[ally]",
        "[allies]",
        "[guild]",
        "[clan]",
        "[colony]",
        "[town]",
        "[officer]",
        "[staff]",
        "[admin]",
        "[mod]",
        "[local]",
        "[proximity]",
        "[whisper]",
        "[pm]",
        "[dm]",
        "(party)",
        "(team)",
        "(guild)",
        "(clan)",
        "(colony)",
        "(town)",
        "(staff)",
        "(local)",
        "(proximity)",
        "(whisper)",
        "(pm)",
        "(dm)"
    );

    private PublicChatFilter() {
    }

    public static boolean isPublicChat(String translationKey, String formattedText, String rawText) {
        return isPublicChat(translationKey, formattedText, rawText, List.of());
    }

    public static boolean isPublicChat(
        String translationKey, String formattedText, String rawText, List<String> ignoredPrefixes) {
        if (translationKey != null && !translationKey.isBlank()) {
            String key = translationKey.strip().toLowerCase(Locale.ROOT);
            for (String blockedPrefix : BLOCKED_TRANSLATION_PREFIXES) {
                if (key.startsWith(blockedPrefix)) {
                    return false;
                }
            }
        }
        String header = extractHeader(formattedText, rawText);
        if (!header.isEmpty()) {
            String lowerHeader = header.toLowerCase(Locale.ROOT);
            for (String tag : BLOCKED_CHANNEL_TAGS) {
                if (lowerHeader.contains(tag)) {
                    return false;
                }
            }
            if (ignoredPrefixes != null) {
                for (String prefix : ignoredPrefixes) {
                    if (prefix != null && !prefix.isBlank()
                        && lowerHeader.contains(prefix.strip().toLowerCase(Locale.ROOT))) {
                        return false;
                    }
                }
            }
            // FTB Teams toggled party chat formats sender as "<Player @PartyName>"
            if (lowerHeader.matches(".*<[^>]+\s+@[^>]+>.*")) {
                return false;
            }
        }
        return true;
    }

    static String extractHeader(String formattedText, String rawText) {
        if (formattedText == null || formattedText.isBlank()) {
            return "";
        }
        String trimmed = formattedText.strip();
        if (rawText != null && !rawText.isEmpty()) {
            int bodyIndex = trimmed.lastIndexOf(rawText);
            if (bodyIndex > 0) {
                return trimmed.substring(0, bodyIndex).strip();
            }
        }
        return "";
    }
}
