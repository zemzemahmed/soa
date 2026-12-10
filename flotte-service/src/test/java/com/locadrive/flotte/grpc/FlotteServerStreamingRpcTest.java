package com.locadrive.flotte.grpc;

import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.repository.InMemoryPositionRepository;
import com.locadrive.flotte.repository.InMemoryReservationBlockRepository;
import com.locadrive.flotte.repository.InMemoryVehicleRepository;
import com.locadrive.flotte.service.TelemetryHub;
import com.locadrive.flotte.service.TelemetryService;
import com.locadrive.flotte.service.VehicleReservationService;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlotteServerStreamingRpcTest {

    private Server server;
    private ManagedChannel channel;
    private FlotteServiceGrpc.FlotteServiceStub asyncStub;
    private InMemoryPositionRepository positionRepository;
    private TelemetryHub telemetryHub;
    private TelemetryService telemetryService;

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        InMemoryVehicleRepository vehicleRepository = InMemoryVehicleRepository.withDefaultVehicles();
        positionRepository = new InMemoryPositionRepository();
        telemetryHub = new TelemetryHub(positionRepository);

        VehicleReservationService reservationService =
                new VehicleReservationService(vehicleRepository, new InMemoryReservationBlockRepository());
        telemetryService = new TelemetryService(vehicleRepository, positionRepository, telemetryHub);

        server = InProcessServerBuilder.forName(serverName)
                .addService(new FlotteServiceImpl(reservationService, telemetryService))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName)
                .build();
        asyncStub = FlotteServiceGrpc.newStub(channel);
    }

    @AfterEach
    void tearDown() throws Exception {
        telemetryHub.shutdown();
        channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @Test
    void shouldDeliverInitialLatestPositionAndSubsequentUpdates() throws Exception {
        telemetryService.recordTelemetry(TelemetrieRequest.newBuilder()
                .setVehiculeId("VH-102")
                .setLatitude(35.6781)
                .setLongitude(10.0963)
                .setVitesse(40.0)
                .setKilometrage(10.25)
                .setTimestamp("2026-12-06T12:00:00Z")
                .build());

        List<PositionResponse> received = new CopyOnWriteArrayList<>();
        CountDownLatch twoUpdatesLatch = new CountDownLatch(2);

        try (Context.CancellableContext ctx = Context.current().withCancellation()) {
            ctx.run(() -> asyncStub.suivrePosition(
                    SuivrePositionRequest.newBuilder().setVehiculeId("VH-102").build(),
                    new StreamObserver<>() {
                        @Override
                        public void onNext(PositionResponse value) {
                            received.add(value);
                            twoUpdatesLatch.countDown();
                        }

                        @Override
                        public void onError(Throwable t) {
                        }

                        @Override
                        public void onCompleted() {
                        }
                    }));

            // Wait briefly until initial position arrives, then publish a second update
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (received.isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(1, received.size(), "Initial position should arrive immediately");

            telemetryService.recordTelemetry(TelemetrieRequest.newBuilder()
                    .setVehiculeId("VH-102")
                    .setLatitude(35.6785)
                    .setLongitude(10.0970)
                    .setVitesse(55.0)
                    .setKilometrage(10.75)
                    .setTimestamp("2026-12-06T12:00:01Z")
                    .build());

            assertTrue(twoUpdatesLatch.await(5, TimeUnit.SECONDS));
            assertEquals(2, received.size());
            assertEquals(35.6781, received.get(0).getLatitude(), 1e-6);
            assertEquals(10.25, received.get(0).getKilometrage(), 1e-6);
            assertEquals(35.6785, received.get(1).getLatitude(), 1e-6);
            assertEquals(10.75, received.get(1).getKilometrage(), 1e-6);

            ctx.cancel(null);
        }
    }

    @Test
    void shouldSupportMultipleSubscribersAndIsolateByVehicle() throws Exception {
        List<PositionResponse> sub1Updates = new CopyOnWriteArrayList<>();
        List<PositionResponse> sub2Updates = new CopyOnWriteArrayList<>();
        List<PositionResponse> otherVehicleUpdates = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(2);

        try (Context.CancellableContext ctx = Context.current().withCancellation()) {
            ctx.run(() -> {
                asyncStub.suivrePosition(
                        SuivrePositionRequest.newBuilder().setVehiculeId("VH-102").build(),
                        collectingObserver(sub1Updates, latch));
                asyncStub.suivrePosition(
                        SuivrePositionRequest.newBuilder().setVehiculeId("VH-102").build(),
                        collectingObserver(sub2Updates, latch));
                asyncStub.suivrePosition(
                        SuivrePositionRequest.newBuilder().setVehiculeId("VH-101").build(),
                        collectingObserver(otherVehicleUpdates, new CountDownLatch(1)));
            });

            waitForSubscriberCount("VH-102", 2);
            waitForSubscriberCount("VH-101", 1);

            telemetryHub.publish(new VehiclePosition(
                    "VH-102", 35.6800, 10.0990, 62.0, Instant.parse("2026-12-06T12:05:00Z")));

            assertTrue(latch.await(5, TimeUnit.SECONDS));
            assertEquals(1, sub1Updates.size());
            assertEquals(1, sub2Updates.size());
            assertTrue(otherVehicleUpdates.isEmpty(), "VH-101 subscriber must not receive VH-102 updates");

            ctx.cancel(null);
        }
    }

    @Test
    void shouldReturnNotFoundForUnknownVehicleSubscription() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        asyncStub.suivrePosition(
                SuivrePositionRequest.newBuilder().setVehiculeId("VH-UNKNOWN").build(),
                new StreamObserver<>() {
                    @Override
                    public void onNext(PositionResponse value) {
                    }

                    @Override
                    public void onError(Throwable t) {
                        errorRef.set(t);
                        done.countDown();
                    }

                    @Override
                    public void onCompleted() {
                        done.countDown();
                    }
                });

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertNotNull(errorRef.get());
        assertEquals(Status.Code.NOT_FOUND, Status.fromThrowable(errorRef.get()).getCode());
    }

    @Test
    void shouldRemoveSubscriberWhenClientCancelsStream() throws Exception {
        CountDownLatch firstReceived = new CountDownLatch(1);
        List<PositionResponse> updates = new CopyOnWriteArrayList<>();

        Context.CancellableContext ctx = Context.current().withCancellation();
        ctx.run(() -> asyncStub.suivrePosition(
                SuivrePositionRequest.newBuilder().setVehiculeId("VH-103").build(),
                collectingObserver(updates, firstReceived)));

        waitForSubscriberCount("VH-103", 1);

        telemetryHub.publish(new VehiclePosition(
                "VH-103", 36.8000, 10.1800, 48.0, Instant.parse("2026-12-06T12:10:00Z")));
        assertTrue(firstReceived.await(5, TimeUnit.SECONDS));

        ctx.cancel(null);
        ctx.close();

        waitForSubscriberCount("VH-103", 0);
        assertEquals(0, telemetryHub.getSubscriberCount("VH-103"));
    }

    private void waitForSubscriberCount(String vehiculeId, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (telemetryHub.getSubscriberCount(vehiculeId) != expected && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(expected, telemetryHub.getSubscriberCount(vehiculeId));
    }

    private static StreamObserver<PositionResponse> collectingObserver(
            List<PositionResponse> target,
            CountDownLatch latch) {
        return new StreamObserver<>() {
            @Override
            public void onNext(PositionResponse value) {
                target.add(value);
                latch.countDown();
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onCompleted() {
            }
        };
    }
}
