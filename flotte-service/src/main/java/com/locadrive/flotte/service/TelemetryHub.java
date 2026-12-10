package com.locadrive.flotte.service;

import com.locadrive.flotte.grpc.PositionResponse;
import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.repository.PositionRepository;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory bounded publish/subscribe hub for live vehicle GPS position streaming.
 * Ensures:
 * - multiple subscribers per vehicle,
 * - vehicle-scoped isolation,
 * - immediate delivery of the latest known position upon subscription,
 * - bounded per-subscriber queues (evicting oldest stale positions on overflow),
 * - clean removal on client cancellation/disconnect and graceful completion on server shutdown.
 */
public class TelemetryHub {

    public static final int DEFAULT_SUBSCRIBER_QUEUE_CAPACITY = 128;

    private static final Logger log = LoggerFactory.getLogger(TelemetryHub.class);

    private sealed interface DeliveryItem permits PositionUpdate, CompleteStream {
    }

    private record PositionUpdate(PositionResponse response) implements DeliveryItem {
    }

    private record CompleteStream() implements DeliveryItem {
    }

    private final PositionRepository positionRepository;
    private final int subscriberQueueCapacity;
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SubscriberSession>> subscribersByVehicle =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> vehicleSyncLocks = new ConcurrentHashMap<>();
    private final AtomicLong sessionIdGenerator = new AtomicLong(0);
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    public TelemetryHub(PositionRepository positionRepository) {
        this(positionRepository, DEFAULT_SUBSCRIBER_QUEUE_CAPACITY);
    }

    public TelemetryHub(PositionRepository positionRepository, int subscriberQueueCapacity) {
        this.positionRepository = Objects.requireNonNull(positionRepository, "positionRepository must not be null");
        if (subscriberQueueCapacity < 1) {
            throw new IllegalArgumentException("subscriberQueueCapacity must be >= 1");
        }
        this.subscriberQueueCapacity = subscriberQueueCapacity;
    }

    /**
     * Updates the vehicle's latest known position and publishes it to all active subscribers of that vehicle.
     */
    public void publish(VehiclePosition position) {
        Objects.requireNonNull(position, "position must not be null");
        if (shuttingDown.get()) {
            return;
        }

        PositionResponse response = toProto(position);
        List<SubscriberSession> targets;
        synchronized (syncLockFor(position.vehiculeId())) {
            positionRepository.saveLatestPosition(position);
            CopyOnWriteArrayList<SubscriberSession> list = subscribersByVehicle.get(position.vehiculeId());
            targets = (list == null || list.isEmpty()) ? List.of() : List.copyOf(list);
        }

        for (SubscriberSession session : targets) {
            if (!session.enqueuePosition(response)) {
                removeSubscriber(position.vehiculeId(), session);
            }
        }
    }

    /**
     * Registers a gRPC server-streaming observer for live positions of {@code vehiculeId}.
     * Must be called on the gRPC service handler thread before returning so cancel handlers are registered safely.
     */
    public void subscribe(String vehiculeId, StreamObserver<PositionResponse> responseObserver) {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(responseObserver, "responseObserver must not be null");

        if (shuttingDown.get()) {
            safeComplete(responseObserver);
            return;
        }

        long sessionId = sessionIdGenerator.incrementAndGet();
        SubscriberSession session = new SubscriberSession(
                sessionId,
                vehiculeId,
                responseObserver,
                subscriberQueueCapacity);

        if (responseObserver instanceof ServerCallStreamObserver<PositionResponse> serverObserver) {
            serverObserver.setOnCancelHandler(() -> {
                log.info("Client annule le suivi GPS pour le vehicule {} (session={})", vehiculeId, sessionId);
                session.cancelByClient();
                removeSubscriber(vehiculeId, session);
            });
            serverObserver.setOnCloseHandler(() -> {
                session.cancelByClient();
                removeSubscriber(vehiculeId, session);
            });
            if (serverObserver.isCancelled()) {
                log.debug("Flux deja annule avant inscription pour {} (session={})", vehiculeId, sessionId);
                return;
            }
        }

        synchronized (syncLockFor(vehiculeId)) {
            if (shuttingDown.get()) {
                safeComplete(responseObserver);
                return;
            }
            subscribersByVehicle
                    .computeIfAbsent(vehiculeId, ignored -> new CopyOnWriteArrayList<>())
                    .add(session);

            Optional<VehiclePosition> latest = positionRepository.findLatestPosition(vehiculeId);
            latest.ifPresent(pos -> session.enqueuePosition(toProto(pos)));
        }

        log.info("Nouvel abonne GPS enregistre : vehicule={}, session={}", vehiculeId, sessionId);
        session.startDeliveryThread();
    }

    public int getSubscriberCount(String vehiculeId) {
        CopyOnWriteArrayList<SubscriberSession> list = subscribersByVehicle.get(vehiculeId);
        return list == null ? 0 : list.size();
    }

    public int getTotalSubscriberCount() {
        return subscribersByVehicle.values().stream().mapToInt(List::size).sum();
    }

    /**
     * Gracefully completes and cleans up all active streaming subscriptions during server shutdown.
     */
    public void shutdown() {
        if (!shuttingDown.compareAndSet(false, true)) {
            return;
        }
        List<SubscriberSession> allSessions = new ArrayList<>();
        for (String vehiculeId : List.copyOf(subscribersByVehicle.keySet())) {
            CopyOnWriteArrayList<SubscriberSession> removed = subscribersByVehicle.remove(vehiculeId);
            if (removed != null) {
                allSessions.addAll(removed);
            }
        }
        log.info("Arret du TelemetryHub : fermeture de {} flux de suivi actifs", allSessions.size());
        for (SubscriberSession session : allSessions) {
            session.requestGracefulClose();
        }
        for (SubscriberSession session : allSessions) {
            session.awaitStop(1500);
        }
    }

    private void removeSubscriber(String vehiculeId, SubscriberSession session) {
        CopyOnWriteArrayList<SubscriberSession> list = subscribersByVehicle.get(vehiculeId);
        if (list != null) {
            list.remove(session);
        }
    }

    private Object syncLockFor(String vehiculeId) {
        return vehicleSyncLocks.computeIfAbsent(vehiculeId, ignored -> new Object());
    }

    private static PositionResponse toProto(VehiclePosition position) {
        return PositionResponse.newBuilder()
                .setVehiculeId(position.vehiculeId())
                .setLatitude(position.latitude())
                .setLongitude(position.longitude())
                .setVitesse(position.vitesse())
                .setTimestamp(position.timestamp().toString())
                .setKilometrage(position.kilometrage())
                .build();
    }

    private static void safeComplete(StreamObserver<PositionResponse> observer) {
        try {
            observer.onCompleted();
        } catch (RuntimeException ignored) {
            // Stream already closed or cancelled.
        }
    }

    private final class SubscriberSession {
        private final long id;
        private final String vehiculeId;
        private final StreamObserver<PositionResponse> responseObserver;
        private final ServerCallStreamObserver<PositionResponse> serverObserver;
        private final ArrayBlockingQueue<DeliveryItem> queue;
        private final Object queueLock = new Object();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicBoolean cancelledByClient = new AtomicBoolean(false);
        private volatile Thread deliveryThread;

        private SubscriberSession(
                long id,
                String vehiculeId,
                StreamObserver<PositionResponse> responseObserver,
                int capacity) {
            this.id = id;
            this.vehiculeId = vehiculeId;
            this.responseObserver = responseObserver;
            this.serverObserver = (responseObserver instanceof ServerCallStreamObserver<PositionResponse> scso)
                    ? scso
                    : null;
            this.queue = new ArrayBlockingQueue<>(capacity);
        }

        private void startDeliveryThread() {
            this.deliveryThread = Thread.ofVirtual()
                    .name("telemetry-sub-" + vehiculeId + "-" + id)
                    .start(this::runDeliveryLoop);
        }

        private boolean enqueuePosition(PositionResponse position) {
            if (closed.get() || isObserverCancelled()) {
                return false;
            }
            synchronized (queueLock) {
                if (closed.get()) {
                    return false;
                }
                while (queue.remainingCapacity() == 0) {
                    DeliveryItem evicted = queue.poll();
                    if (evicted != null) {
                        log.debug("File d'attente saturee pour session={}, ancienne position ecartee", id);
                    }
                }
                return queue.offer(new PositionUpdate(position));
            }
        }

        private void cancelByClient() {
            cancelledByClient.set(true);
            if (closed.compareAndSet(false, true)) {
                synchronized (queueLock) {
                    queue.clear();
                }
                Thread thread = this.deliveryThread;
                if (thread != null) {
                    thread.interrupt();
                }
            }
        }

        private void requestGracefulClose() {
            if (closed.compareAndSet(false, true)) {
                synchronized (queueLock) {
                    while (queue.remainingCapacity() == 0) {
                        queue.poll();
                    }
                    queue.offer(new CompleteStream());
                }
            }
        }

        private void awaitStop(long timeoutMillis) {
            Thread thread = this.deliveryThread;
            if (thread != null) {
                try {
                    thread.join(timeoutMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        private boolean isObserverCancelled() {
            return serverObserver != null && serverObserver.isCancelled();
        }

        private void runDeliveryLoop() {
            try {
                while (true) {
                    if (cancelledByClient.get() || isObserverCancelled()) {
                        break;
                    }
                    DeliveryItem item = queue.take();
                    if (item instanceof CompleteStream) {
                        if (!cancelledByClient.get() && !isObserverCancelled()) {
                            safeComplete(responseObserver);
                        }
                        break;
                    }
                    if (item instanceof PositionUpdate(PositionResponse response)) {
                        if (cancelledByClient.get() || isObserverCancelled()) {
                            break;
                        }
                        try {
                            responseObserver.onNext(response);
                        } catch (Throwable ex) {
                            log.debug("Echec d'envoi vers abonne {} (vehicule={}) : {}",
                                    id, vehiculeId, ex.getMessage());
                            cancelledByClient.set(true);
                            closed.set(true);
                            break;
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                closed.set(true);
                removeSubscriber(vehiculeId, this);
                log.debug("Session de suivi GPS fermee : vehicule={}, session={}", vehiculeId, id);
            }
        }
    }
}
