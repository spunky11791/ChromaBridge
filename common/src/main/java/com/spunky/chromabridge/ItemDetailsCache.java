package com.spunky.chromabridge;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public final class ItemDetailsCache {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Map<String, ItemCard> cards;

    public ItemDetailsCache(int maximumEntries) {
        if (maximumEntries < 1) {
            throw new IllegalArgumentException("Cache bound must be positive");
        }
        cards = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ItemCard> eldest) {
                return size() > maximumEntries;
            }
        };
    }

    public synchronized String store(ItemCard card) {
        byte[] token = new byte[9];
        RANDOM.nextBytes(token);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(token);
        cards.put(key, card);
        return key;
    }

    public synchronized Optional<ItemCard> get(String key) {
        return key == null ? Optional.empty() : Optional.ofNullable(cards.get(key));
    }

    public synchronized int size() {
        return cards.size();
    }
}
