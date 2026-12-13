package com.spunky.chromabridge;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

final class ChannelSendQueueTest {
    @Test
    void reportsRejectedSubmissionWhenBoundedQueueIsFull() throws Exception {
        ConnectionCircuitBreaker connection = new ConnectionCircuitBreaker();
        connection.markConnected();
        ChannelSendQueue queue = new ChannelSendQueue("test", connection, 1);
        CountDownLatch running = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            assertTrue(queue.submit(() -> {
                running.countDown();
                try {
                    release.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(running.await(2, TimeUnit.SECONDS));
            assertTrue(queue.submit(() -> { }));
            assertFalse(queue.submit(() -> { }));
            assertEquals(1, queue.droppedCount());
        } finally {
            release.countDown();
            queue.close();
        }
    }
}
