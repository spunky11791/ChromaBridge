package com.spunky.chromabridge;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

public final class ItemDetailsCache {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final ExpiringLruCache<String, ItemCard> cards;

    public ItemDetailsCache(int maximumEntries, long ttlMillis) {
        cards = new ExpiringLruCache<>(maximumEntries, ttlMillis);
    }

    public String store(ItemCard card) {
        byte[] token = new byte[9];
        RANDOM.nextBytes(token);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        cards.put(key, card);
        return key;
    }

    public Optional<ItemCard> get(String key) {
        return key == null ? Optional.empty() : cards.get(key);
    }

    public int size() {
        return cards.size();
    }
}
