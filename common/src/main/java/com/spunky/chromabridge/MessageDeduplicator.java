package com.spunky.chromabridge;

import java.util.LinkedHashMap;

public final class MessageDeduplicator {
    private final int maximumEntries;
    private final long windowMillis;
    private final LinkedHashMap<String, Long> accepted = new LinkedHashMap<>(16, 0.75f, true);

    public MessageDeduplicator(int maximumEntries, long windowMillis) {
        if (maximumEntries < 1 || windowMillis < 1) {
            throw new IllegalArgumentException("Deduplication bounds must be positive");
        }
        this.maximumEntries = maximumEntries;
        this.windowMillis = windowMillis;
    }

    public synchronized boolean accept(String key, long nowMillis) {
        accepted.entrySet().removeIf(entry -> nowMillis - entry.getValue() >= windowMillis);
        Long previous = accepted.get(key);
        if (previous != null && nowMillis - previous < windowMillis) {
            return false;
        }
        accepted.put(key, nowMillis);
        while (accepted.size() > maximumEntries) {
            String oldest = accepted.keySet().iterator().next();
            accepted.remove(oldest);
        }
        return true;
    }
}
