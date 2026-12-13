package com.spunky.chromabridge;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class MojangAvatarCache {
    private static final String AVATAR_BASE = "https://mc-heads.net/avatar/";

    private MojangAvatarCache() { }

    public static CompletableFuture<String> resolve(UUID playerId) {
        if (playerId == null) {
            return CompletableFuture.completedFuture(null);
        }
        return CompletableFuture.completedFuture(AVATAR_BASE + playerId.toString().replace("-", "") + "/64");
    }

    public static CompletableFuture<String> resolve(UUID playerId, String username) {
        if (playerId != null) {
            return resolve(playerId);
        }
        if (username != null && username.matches("[A-Za-z0-9_]{1,16}")) {
            return CompletableFuture.completedFuture(AVATAR_BASE + username + "/64");
        }
        return CompletableFuture.completedFuture(null);
    }
}
