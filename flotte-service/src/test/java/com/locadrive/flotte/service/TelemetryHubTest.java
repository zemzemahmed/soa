package com.locadrive.flotte.service;

import com.locadrive.flotte.grpc.PositionResponse;
import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.repository.InMemoryPositionRepository;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TelemetryHubTest {

    @Test
    void boundedQueueShouldEvictOldestUpdatesWhenSubscriberIsSlow() throws Exception {
        TelemetryHub hub = new TelemetryHub(new InMemoryPositionRepository(), 3);
        CountDownLatch slowSubscriberStarted = new CountDownLatch(1);
        CountDownLatch releaseSlowSubscriber = new CountDownLatch(1);
        CountDownLatch streamCompleted = new CountDownLatch(1);
        List<PositionResponse> received = new CopyOnWriteArrayList<>();

        hub.subscribe("VH-101", new StreamObserver<>() {
            @Override
            public void onNext(PositionResponse value) {
                received.add(value);
                if (received.size() == 1) {
                    slowSubscriberStarted.countDown();
                    try {
                        releaseSlowSubscriber.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }

            @Override
            public void onError(Throwable t) {
                streamCompleted.countDown();
            }

            @Override
            public void onCompleted() {
                streamCompleted.countDown();
            }
        });

        // Wait until subscriber is registered, then send #0 to block delivery thread
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (hub.getSubscriberCount("VH-101") != 1 && System.nanoTime() < deadline) {
            Thread.sleep(5);
        }

        hub.publish(new VehiclePosition("VH-101", 35.0, 10.0, 10.0, Instant.parse("2026-12-06T12:00:00Z")));
        assertTrue(slowSubscriberStarted.await(5, TimeUnit.SECONDS));

        // Publish 10 more updates while delivery thread is blocked; capacity=3 must retain latest updates only
        for (int i = 1; i <= 10; i++) {
            hub.publish(new VehiclePosition(
                    "VH-101", 35.0 + i, 10.0 + i, 20.0 + i,
                    Instant.parse("2026-12-06T12:00:00Z").plusSeconds(i)));
        }

        releaseSlowSubscriber.countDown();
        hub.shutdown();
        assertTrue(streamCompleted.await(5, TimeUnit.SECONDS));

        // Delivered: #0 + at most 3 newest buffered updates (since shutdown also takes a slot or completes)
        assertTrue(received.size() <= 4, "Queue capacity=3 must bound buffered deliveries");
        assertEquals(0, hub.getTotalSubscriberCount());
    }
}
