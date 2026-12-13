package com.spunky.chromabridge;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class ChannelSendQueue implements AutoCloseable {
    private final ConnectionCircuitBreaker connection;
    private final ThreadPoolExecutor executor;
    private final AtomicLong dropped = new AtomicLong();

    public ChannelSendQueue(String channelKey, ConnectionCircuitBreaker connection, int maximumPending) {
        if (maximumPending < 1) {
            throw new IllegalArgumentException("Queue bound must be positive");
        }
        this.connection = connection;
        this.executor = new ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(maximumPending),
            task -> {
                Thread thread = new Thread(task, "chromabridge-discord-" + safeName(channelKey));
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.AbortPolicy()
        );
    }

    public boolean submit(Runnable send) {
        if (!connection.canRelay() || executor.isShutdown()) {
            dropped.incrementAndGet();
            return false;
        }
        try {
            executor.execute(() -> {
                if (!connection.canRelay()) {
                    dropped.incrementAndGet();
                    return;
                }
                send.run();
            });
            return true;
        } catch (RejectedExecutionException exception) {
            dropped.incrementAndGet();
            return false;
        }
    }

    public void discardPending() {
        dropped.addAndGet(executor.getQueue().size());
        executor.getQueue().clear();
    }

    public long droppedCount() {
        return dropped.get();
    }

    @Override
    public void close() {
        discardPending();
        executor.shutdownNow();
    }

    private static String safeName(String value) {
        if (value == null || value.isBlank()) {
            return "default";
        }
        return value.replaceAll("[^A-Za-z0-9_-]", "_");
    }
}
