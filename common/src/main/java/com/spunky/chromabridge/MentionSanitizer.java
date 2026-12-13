package com.spunky.chromabridge;

import java.util.regex.Pattern;

public final class MentionSanitizer {
    private static final Pattern MASS_MENTION = Pattern.compile("(?i)@(everyone|here)\\b");
    private static final Pattern ROLE_MENTION = Pattern.compile("<@&(\\d{5,})>");
    private static final Pattern USER_MENTION = Pattern.compile("<@!?(\\d{5,})>");
    private static final Pattern LITERAL_ROLE_MENTION = Pattern.compile("@&");

    private MentionSanitizer() {
    }

    public static String sanitize(String message) {
        if (message == null || message.isEmpty()) {
            return message == null ? "" : message;
        }
        String safe = MASS_MENTION.matcher(message).replaceAll("@\u200b$1");
        safe = LITERAL_ROLE_MENTION.matcher(safe).replaceAll("@\u200b&");
        safe = ROLE_MENTION.matcher(safe).replaceAll("<@\u200b&$1>");
        return USER_MENTION.matcher(safe).replaceAll("<@\u200b$1>");
    }
}
