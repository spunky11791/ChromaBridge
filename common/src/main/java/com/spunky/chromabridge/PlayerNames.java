package com.spunky.chromabridge;

/** Cleans a player's displayed name (rank prefix, username, suffix) for Discord. */
public final class PlayerNames {
    private static final int MAX_LENGTH = 80;

    private PlayerNames() {
    }

    public static String display(String displayName, String profileName) {
        String cleaned = clean(displayName);
        if (!cleaned.isBlank()) {
            return cleaned;
        }
        String fallback = clean(profileName);
        return fallback.isBlank() ? "Player" : fallback;
    }

    static String clean(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replaceAll("\u00a7[0-9A-FK-ORa-fk-or]", "")
            .replaceAll("[\\p{Cntrl}&&[^ ]]", " ")
            .replaceAll("\\s+", " ")
            .strip();
        return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH).strip();
    }
}
