package com.locadrive.flotte.grpc;

import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.repository.InMemoryPositionRepository;
import com.locadrive.flotte.repository.InMemoryReservationBlockRepository;
import com.locadrive.flotte.repository.InMemoryVehicleRepository;
import com.locadrive.flotte.service.TelemetryHub;
import com.locadrive.flotte.service.TelemetryService;
import com.locadrive.flotte.service.VehicleReservationService;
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
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlotteClientStreamingRpcTest {

    private Server server;
    private ManagedChannel channel;
    private FlotteServiceGrpc.FlotteServiceStub asyncStub;
    private InMemoryPositionRepository positionRepository;
    private TelemetryHub telemetryHub;

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        InMemoryVehicleRepository vehicleRepository = InMemoryVehicleRepository.withDefaultVehicles();
        positionRepository = new InMemoryPositionRepository();
        telemetryHub = new TelemetryHub(positionRepository);

        VehicleReservationService reservationService =
                new VehicleReservationService(vehicleRepository, new InMemoryReservationBlockRepository());
        TelemetryService telemetryService =
                new TelemetryService(vehicleRepository, positionRepository, telemetryHub);

        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new FlotteServiceImpl(reservationService, telemetryService))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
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
    void shouldAcceptMultipleMeasurementsVerifyCountAndUpdateLatestPosition() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<TelemetrieResponse> responseRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
                responseRef.set(value);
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

        for (int i = 0; i < 5; i++) {
            requestObserver.onNext(TelemetrieRequest.newBuilder()
                    .setVehiculeId("VH-101")
                    .setLatitude(35.6781 + i * 0.0002)
                    .setLongitude(10.0963 + i * 0.0003)
                    .setVitesse(45.0 + i * 2.5)
                    .setKilometrage(120.0 + i * 0.5)
                    .setTimestamp(Instant.parse("2026-12-06T12:00:0" + i + "Z").toString())
                    .build());
        }
        requestObserver.onCompleted();

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(null, errorRef.get());
        TelemetrieResponse response = responseRef.get();
        assertNotNull(response);
        assertTrue(response.getSuccess());
        assertEquals(5L, response.getNombreMesuresRecues());

        Optional<VehiclePosition> latest = positionRepository.findLatestPosition("VH-101");
        assertTrue(latest.isPresent());
        assertEquals(35.6789, latest.get().latitude(), 1e-6);
        assertEquals(10.0975, latest.get().longitude(), 1e-6);
        assertEquals(55.0, latest.get().vitesse(), 1e-6);
        assertEquals(122.0, latest.get().kilometrage(), 1e-6);
    }

    @Test
    void shouldRejectInvalidCoordinatesWithInvalidArgument() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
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

        requestObserver.onNext(TelemetrieRequest.newBuilder()
                .setVehiculeId("VH-102")
                .setLatitude(120.0) // invalid > 90
                .setLongitude(10.0963)
                .setVitesse(50.0)
                .setTimestamp("2026-12-06T12:00:00Z")
                .build());

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertNotNull(errorRef.get());
        assertEquals(Status.Code.INVALID_ARGUMENT, Status.fromThrowable(errorRef.get()).getCode());
        assertTrue(positionRepository.findLatestPosition("VH-102").isEmpty());
    }

    @Test
    void shouldRejectNegativeSpeedAndInvalidTimestamp() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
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

        requestObserver.onNext(TelemetrieRequest.newBuilder()
                .setVehiculeId("VH-102")
                .setLatitude(35.6781)
                .setLongitude(10.0963)
                .setVitesse(-5.0)
                .setTimestamp("2026-12-06T12:00:00Z")
                .build());

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(Status.Code.INVALID_ARGUMENT, Status.fromThrowable(errorRef.get()).getCode());
    }

    @Test
    void shouldRejectNegativeKilometrageWithInvalidArgument() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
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

        requestObserver.onNext(TelemetrieRequest.newBuilder()
                .setVehiculeId("VH-102")
                .setLatitude(35.6781)
                .setLongitude(10.0963)
                .setVitesse(45.0)
                .setKilometrage(-1.5)
                .setTimestamp("2026-12-06T12:00:00Z")
                .build());

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(Status.Code.INVALID_ARGUMENT, Status.fromThrowable(errorRef.get()).getCode());
    }

    @Test
    void shouldRejectUnknownVehicleInTelemetryStreamWithNotFound() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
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

        requestObserver.onNext(TelemetrieRequest.newBuilder()
                .setVehiculeId("VH-404")
                .setLatitude(35.6781)
                .setLongitude(10.0963)
                .setVitesse(40.0)
                .setTimestamp("2026-12-06T12:00:00Z")
                .build());

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(Status.Code.NOT_FOUND, Status.fromThrowable(errorRef.get()).getCode());
    }

    @Test
    void shouldHandleCompletedEmptyStreamCleanly() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<TelemetrieResponse> responseRef = new AtomicReference<>();

        StreamObserver<TelemetrieRequest> requestObserver = asyncStub.envoyerTelemetrie(new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieResponse value) {
                responseRef.set(value);
            }

            @Override
            public void onError(Throwable t) {
                done.countDown();
            }

            @Override
            public void onCompleted() {
                done.countDown();
            }
        });

        requestObserver.onCompleted();

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertNotNull(responseRef.get());
        assertTrue(responseRef.get().getSuccess());
        assertEquals(0L, responseRef.get().getNombreMesuresRecues());
    }
}
