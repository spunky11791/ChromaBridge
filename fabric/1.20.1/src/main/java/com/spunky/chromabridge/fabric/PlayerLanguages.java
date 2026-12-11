package com.spunky.chromabridge.fabric;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Vanilla 1.20.1 does not keep the client language on ServerPlayer, so a mixin records it here. */
public final class PlayerLanguages {
    private static final Map<UUID, String> LANGUAGES = new ConcurrentHashMap<>();

    private PlayerLanguages() {
    }

    public static void remember(UUID playerId, String language) {
        if (language != null && !language.isBlank()) {
            LANGUAGES.put(playerId, language);
        }
    }

    public static String get(UUID playerId) {
        return LANGUAGES.get(playerId);
    }

    public static void forget(UUID playerId) {
        LANGUAGES.remove(playerId);
    }
}
