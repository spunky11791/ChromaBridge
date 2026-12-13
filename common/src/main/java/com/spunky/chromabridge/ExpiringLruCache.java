package com.spunky.chromabridge;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.function.LongSupplier;

public final class ExpiringLruCache<K, V> {
    private final int maximumEntries;
    private final long ttlMillis;
    private final LongSupplier clock;
    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(16, 0.75f, true);

    public ExpiringLruCache(int maximumEntries, long ttlMillis) {
        this(maximumEntries, ttlMillis, System::currentTimeMillis);
    }

    ExpiringLruCache(int maximumEntries, long ttlMillis, LongSupplier clock) {
        if (maximumEntries < 1 || ttlMillis < 1) {
            throw new IllegalArgumentException("Cache bounds must be positive");
        }
        this.maximumEntries = maximumEntries;
        this.ttlMillis = ttlMillis;
        this.clock = clock;
    }

    public synchronized void put(K key, V value) {
        long now = clock.getAsLong();
        purgeExpired(now);
        entries.put(key, new Entry<>(value, now + ttlMillis));
        while (entries.size() > maximumEntries) {
            K oldest = entries.keySet().iterator().next();
            entries.remove(oldest);
        }
    }

    public synchronized Optional<V> get(K key) {
        long now = clock.getAsLong();
        Entry<V> entry = entries.get(key);
        if (entry == null) {
            purgeExpired(now);
            return Optional.empty();
        }
        if (entry.expiresAtMillis() <= now) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.ofNullable(entry.value());
    }

    public synchronized int size() {
        purgeExpired(clock.getAsLong());
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }

    private void purgeExpired(long now) {
        entries.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
    }

    private record Entry<V>(V value, long expiresAtMillis) {
    }
}
