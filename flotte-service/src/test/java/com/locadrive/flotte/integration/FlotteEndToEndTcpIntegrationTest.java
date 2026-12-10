package com.locadrive.flotte.integration;

import com.locadrive.flotte.grpc.BloquerVehiculeRequest;
import com.locadrive.flotte.grpc.BloquerVehiculeResponse;
import com.locadrive.flotte.grpc.DisponibiliteRequest;
import com.locadrive.flotte.grpc.DisponibiliteResponse;
import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.PositionResponse;
import com.locadrive.flotte.grpc.SuivrePositionRequest;
import com.locadrive.flotte.grpc.TelemetrieRequest;
import com.locadrive.flotte.grpc.TelemetrieResponse;
import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.server.FlotteGrpcServer;
import io.grpc.Context;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end TCP integration tests verifying all 4 gRPC RPCs and server shutdown cleanup.
 */
class FlotteEndToEndTcpIntegrationTest {

    private FlotteGrpcServer server;
    private ManagedChannel channel;

    @BeforeEach
    void setUp() throws Exception {
        server = new FlotteGrpcServer(0);
        server.start();
        channel = Grpc.newChannelBuilderForAddress("localhost", server.getPort(), InsecureChannelCredentials.create())
                .build();
    }

    @AfterEach
    void tearDown() throws Exception {
        channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        server.stop();
    }

    @Test
    void completeGpsStreamingFlowFromSimulatorToTrackingClientOverTcp() throws Exception {
        FlotteServiceGrpc.FlotteServiceStub asyncStub = FlotteServiceGrpc.newStub(channel);

        int expectedUpdates = 6;
        List<PositionResponse> trackedPositions = new CopyOnWriteArrayList<>();
        CountDownLatch trackingLatch = new CountDownLatch(expectedUpdates);

        try (Context.CancellableContext trackingCtx = Context.current().withCancellation()) {
            // 1. Tracking client subscribes to VH-102 over Server Streaming
            trackingCtx.run(() -> asyncStub.suivrePosition(
                    SuivrePositionRequest.newBuilder().setVehiculeId("VH-102").build(),
                    new StreamObserver<>() {
                        @Override
                        public void onNext(PositionResponse value) {
                            trackedPositions.add(value);
                            trackingLatch.countDown();
                        }

                        @Override
                        public void onError(Throwable t) {
                        }

                        @Override
                        public void onCompleted() {
                        }
                    }));

            waitForSubscriberCount("VH-102", 1);

            // 2. Simulated GPS device streams 6 coordinates via Client Streaming
            CountDownLatch telemetryDone = new CountDownLatch(1);
            AtomicReference<TelemetrieResponse> summaryRef = new AtomicReference<>();

            StreamObserver<TelemetrieRequest> telemetrySender = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
                @Override
                public void onNext(TelemetrieResponse value) {
                    summaryRef.set(value);
                }

                @Override
                public void onError(Throwable t) {
                    telemetryDone.countDown();
                }

                @Override
                public void onCompleted() {
                    telemetryDone.countDown();
                }
            });

            double lat = 35.6781;
            double lon = 10.0963;
            for (int i = 0; i < expectedUpdates; i++) {
                telemetrySender.onNext(TelemetrieRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setLatitude(lat + i * 0.0002)
                        .setLongitude(lon + i * 0.0003)
                        .setVitesse(50.0 + i)
                        .setKilometrage(500.0 + i * 0.035)
                        .setTimestamp(Instant.now().toString())
                        .build());
            }
            telemetrySender.onCompleted();

            assertTrue(telemetryDone.await(5, TimeUnit.SECONDS));
            assertNotNull(summaryRef.get());
            assertTrue(summaryRef.get().getSuccess());
            assertEquals(expectedUpdates, summaryRef.get().getNombreMesuresRecues());

            // 3. Tracking client receives all 6 live coordinates
            assertTrue(trackingLatch.await(5, TimeUnit.SECONDS));
            assertEquals(expectedUpdates, trackedPositions.size());
            assertEquals(lat, trackedPositions.get(0).getLatitude(), 1e-6);
            assertEquals(500.0, trackedPositions.get(0).getKilometrage(), 1e-6);
            assertEquals(lat + 5 * 0.0002, trackedPositions.get(5).getLatitude(), 1e-6);
            assertEquals(500.0 + 5 * 0.035, trackedPositions.get(5).getKilometrage(), 1e-6);

            // 4. Repository persisted latest position
            Optional<VehiclePosition> latest = server.getPositionRepository().findLatestPosition("VH-102");
            assertTrue(latest.isPresent());
            assertEquals(lat + 5 * 0.0002, latest.get().latitude(), 1e-6);
            assertEquals(500.0 + 5 * 0.035, latest.get().kilometrage(), 1e-6);

            trackingCtx.cancel(null);
        }
    }

    @Test
    void completeReservationWorkflowOverTcp() {
        FlotteServiceGrpc.FlotteServiceBlockingStub stub = FlotteServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(5, TimeUnit.SECONDS);

        DisponibiliteResponse avail = stub.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                .setVehiculeId("VH-101")
                .setDateDebut("2026-12-20")
                .setDateFin("2026-12-23")
                .build());
        assertTrue(avail.getDisponible());

        BloquerVehiculeResponse blocked = stub.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                .setVehiculeId("VH-101")
                .setDateDebut("2026-12-20")
                .setDateFin("2026-12-23")
                .setReservationId("RES-TCP-1")
                .build());
        assertTrue(blocked.getSuccess());

        DisponibiliteResponse unavailable = stub.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                .setVehiculeId("VH-101")
                .setDateDebut("2026-12-21")
                .setDateFin("2026-12-22")
                .build());
        assertFalse(unavailable.getDisponible());

        StatusRuntimeException rejected = assertThrows(StatusRuntimeException.class,
                () -> stub.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-21")
                        .setDateFin("2026-12-22")
                        .setReservationId("RES-TCP-2")
                        .build()));
        assertEquals(Status.Code.FAILED_PRECONDITION, rejected.getStatus().getCode());
    }

    @Test
    void serverShutdownShouldCompleteActiveTrackingStreamsCleanly() throws Exception {
        FlotteServiceGrpc.FlotteServiceStub asyncStub = FlotteServiceGrpc.newStub(channel);
        CountDownLatch streamCompleted = new CountDownLatch(1);

        asyncStub.suivrePosition(
                SuivrePositionRequest.newBuilder().setVehiculeId("VH-101").build(),
                new StreamObserver<>() {
                    @Override
                    public void onNext(PositionResponse value) {
                    }

                    @Override
                    public void onError(Throwable t) {
                    }

                    @Override
                    public void onCompleted() {
                        streamCompleted.countDown();
                    }
                });

        waitForSubscriberCount("VH-101", 1);

        server.stop();

        assertTrue(streamCompleted.await(5, TimeUnit.SECONDS),
                "Active server streams should complete cleanly upon server shutdown");
        assertEquals(0, server.getTelemetryHub().getTotalSubscriberCount());
    }

    private void waitForSubscriberCount(String vehiculeId, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (server.getTelemetryHub().getSubscriberCount(vehiculeId) != expected
                && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(expected, server.getTelemetryHub().getSubscriberCount(vehiculeId));
    }
}
