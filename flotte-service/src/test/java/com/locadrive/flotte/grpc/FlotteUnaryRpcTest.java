package com.locadrive.flotte.grpc;

import com.locadrive.flotte.repository.InMemoryPositionRepository;
import com.locadrive.flotte.repository.InMemoryReservationBlockRepository;
import com.locadrive.flotte.repository.InMemoryVehicleRepository;
import com.locadrive.flotte.repository.VehicleRepository;
import com.locadrive.flotte.service.TelemetryHub;
import com.locadrive.flotte.service.TelemetryService;
import com.locadrive.flotte.service.VehicleReservationService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlotteUnaryRpcTest {

    private Server server;
    private ManagedChannel channel;
    private FlotteServiceGrpc.FlotteServiceBlockingStub blockingStub;
    private InMemoryReservationBlockRepository blockRepository;
    private TelemetryHub telemetryHub;

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        InMemoryVehicleRepository vehicleRepository = InMemoryVehicleRepository.withDefaultVehicles();
        blockRepository = new InMemoryReservationBlockRepository();
        InMemoryPositionRepository positionRepository = new InMemoryPositionRepository();
        telemetryHub = new TelemetryHub(positionRepository);

        VehicleReservationService reservationService =
                new VehicleReservationService(vehicleRepository, blockRepository);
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
        blockingStub = FlotteServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() throws Exception {
        telemetryHub.shutdown();
        channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @Test
    void verifierDisponibiliteShouldReturnTrueForExistingAvailableVehicle() {
        DisponibiliteResponse response = blockingStub.verifierDisponibilite(
                DisponibiliteRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-10")
                        .setDateFin("2026-12-13")
                        .build());

        assertEquals("VH-101", response.getVehiculeId());
        assertTrue(response.getDisponible());
        assertFalse(response.getMessage().isBlank());
    }

    @Test
    void verifierDisponibiliteShouldReturnFalseWhenVehicleAlreadyBlocked() {
        blockingStub.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                .setVehiculeId("VH-101")
                .setDateDebut("2026-12-10")
                .setDateFin("2026-12-15")
                .setReservationId("RES-100")
                .build());

        DisponibiliteResponse response = blockingStub.verifierDisponibilite(
                DisponibiliteRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-12")
                        .setDateFin("2026-12-14")
                        .build());

        assertEquals("VH-101", response.getVehiculeId());
        assertFalse(response.getDisponible());
    }

    @Test
    void verifierDisponibiliteShouldReturnNotFoundForUnknownVehicle() {
        StatusRuntimeException ex = assertThrows(StatusRuntimeException.class,
                () -> blockingStub.verifierDisponibilite(
                        DisponibiliteRequest.newBuilder()
                                .setVehiculeId("VH-999")
                                .setDateDebut("2026-12-10")
                                .setDateFin("2026-12-12")
                                .build()));

        assertEquals(Status.Code.NOT_FOUND, ex.getStatus().getCode());
    }

    @Test
    void verifierDisponibiliteShouldReturnInvalidArgumentForInvalidDateRange() {
        StatusRuntimeException ex = assertThrows(StatusRuntimeException.class,
                () -> blockingStub.verifierDisponibilite(
                        DisponibiliteRequest.newBuilder()
                                .setVehiculeId("VH-101")
                                .setDateDebut("2026-12-15")
                                .setDateFin("2026-12-10")
                                .build()));

        assertEquals(Status.Code.INVALID_ARGUMENT, ex.getStatus().getCode());
    }

    @Test
    void bloquerVehiculeShouldSucceedAndRejectOverlappingReservation() {
        BloquerVehiculeResponse first = blockingStub.bloquerVehicule(
                BloquerVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2026-12-10T09:00:00Z")
                        .setDateFin("2026-12-12T18:00:00Z")
                        .setReservationId("RES-201")
                        .build());
        assertTrue(first.getSuccess());

        StatusRuntimeException overlapEx = assertThrows(StatusRuntimeException.class,
                () -> blockingStub.bloquerVehicule(
                        BloquerVehiculeRequest.newBuilder()
                                .setVehiculeId("VH-102")
                                .setDateDebut("2026-12-11T10:00:00Z")
                                .setDateFin("2026-12-13T10:00:00Z")
                                .setReservationId("RES-202")
                                .build()));

        assertEquals(Status.Code.FAILED_PRECONDITION, overlapEx.getStatus().getCode());
    }

    @Test
    void bloquerVehiculeShouldBeIdempotentForSameReservationId() {
        BloquerVehiculeRequest request = BloquerVehiculeRequest.newBuilder()
                .setVehiculeId("VH-103")
                .setDateDebut("2026-12-10")
                .setDateFin("2026-12-14")
                .setReservationId("RES-IDEMP-1")
                .build();

        BloquerVehiculeResponse first = blockingStub.bloquerVehicule(request);
        BloquerVehiculeResponse second = blockingStub.bloquerVehicule(request);

        assertTrue(first.getSuccess());
        assertTrue(second.getSuccess());
        assertEquals(1, blockRepository.findByVehiculeId("VH-103").size());
    }

    @Test
    void bloquerVehiculeShouldAllowOnlyOneSuccessUnderConcurrentRequests() throws Exception {
        int threads = 20;
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failedPreconditionCount = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final String reservationId = "RES-CONC-" + i;
                tasks.add(() -> {
                    readyLatch.countDown();
                    startLatch.await(5, TimeUnit.SECONDS);
                    try {
                        BloquerVehiculeResponse resp = FlotteServiceGrpc.newBlockingStub(channel)
                                .bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                                        .setVehiculeId("VH-101")
                                        .setDateDebut("2026-12-20")
                                        .setDateFin("2026-12-25")
                                        .setReservationId(reservationId)
                                        .build());
                        if (resp.getSuccess()) {
                            successCount.incrementAndGet();
                        }
                    } catch (StatusRuntimeException ex) {
                        if (ex.getStatus().getCode() == Status.Code.FAILED_PRECONDITION) {
                            failedPreconditionCount.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    }
                    return null;
                });
            }

            List<Future<Void>> futures = new ArrayList<>();
            for (Callable<Void> task : tasks) {
                futures.add(pool.submit(task));
            }
            assertTrue(readyLatch.await(5, TimeUnit.SECONDS));
            startLatch.countDown();

            for (Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        }

        assertEquals(1, successCount.get(), "Exactly one concurrent request must succeed");
        assertEquals(threads - 1, failedPreconditionCount.get(),
                "All competing overlapping requests must fail with FAILED_PRECONDITION");
        assertEquals(1, blockRepository.findByVehiculeId("VH-101").size());
    }

    @Test
    void unexpectedServerExceptionShouldMapToInternalStatus() throws Exception {
        VehicleRepository brokenRepo = new InMemoryVehicleRepository() {
            @Override
            public java.util.Optional<com.locadrive.flotte.model.Vehicle> findById(String vehiculeId) {
                throw new IllegalStateException("Simulated database failure");
            }
        };
        String brokenServerName = InProcessServerBuilder.generateName();
        TelemetryHub localHub = new TelemetryHub(new InMemoryPositionRepository());
        Server brokenServer = InProcessServerBuilder.forName(brokenServerName)
                .directExecutor()
                .addService(new FlotteServiceImpl(
                        new VehicleReservationService(brokenRepo, new InMemoryReservationBlockRepository()),
                        new TelemetryService(brokenRepo, new InMemoryPositionRepository(), localHub)))
                .build()
                .start();
        ManagedChannel brokenChannel = InProcessChannelBuilder.forName(brokenServerName)
                .directExecutor()
                .build();
        try {
            StatusRuntimeException ex = assertThrows(StatusRuntimeException.class,
                    () -> FlotteServiceGrpc.newBlockingStub(brokenChannel)
                            .verifierDisponibilite(DisponibiliteRequest.newBuilder()
                                    .setVehiculeId("VH-101")
                                    .setDateDebut("2026-12-10")
                                    .setDateFin("2026-12-12")
                                    .build()));
            assertEquals(Status.Code.INTERNAL, ex.getStatus().getCode());
        } finally {
            localHub.shutdown();
            brokenChannel.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
            brokenServer.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
        }
    }

    @Test
    void libererVehiculeShouldReleaseExistingBlockIdempotentlyAndAllowRebooking() {
        blockingStub.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                .setVehiculeId("VH-101")
                .setDateDebut("2026-12-10")
                .setDateFin("2026-12-14")
                .setReservationId("RES-LIB-1")
                .build());
        assertFalse(blockingStub.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                .setVehiculeId("VH-101")
                .setDateDebut("2026-12-10")
                .setDateFin("2026-12-14")
                .build()).getDisponible());

        LibererVehiculeResponse firstRelease = blockingStub.libererVehicule(
                LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-10")
                        .setDateFin("2026-12-14")
                        .build());
        assertTrue(firstRelease.getSuccess());
        assertEquals(1, firstRelease.getBlocsLiberes());

        // Second release is idempotent
        LibererVehiculeResponse secondRelease = blockingStub.libererVehicule(
                LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-10")
                        .setDateFin("2026-12-14")
                        .build());
        assertTrue(secondRelease.getSuccess());
        assertEquals(0, secondRelease.getBlocsLiberes());

        // Rebook same vehicle and dates succeeds
        BloquerVehiculeResponse rebooked = blockingStub.bloquerVehicule(
                BloquerVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-10")
                        .setDateFin("2026-12-14")
                        .setReservationId("RES-LIB-2")
                        .build());
        assertTrue(rebooked.getSuccess());
    }

    @Test
    void libererVehiculeShouldHandleUnknownBlockUnknownVehicleAndInvalidDates() {
        LibererVehiculeResponse unknownBlock = blockingStub.libererVehicule(
                LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2026-12-20")
                        .setDateFin("2026-12-22")
                        .setReservationId("RES-NON-EXISTENT")
                        .build());
        assertTrue(unknownBlock.getSuccess());
        assertEquals(0, unknownBlock.getBlocsLiberes());

        StatusRuntimeException notFound = assertThrows(StatusRuntimeException.class,
                () -> blockingStub.libererVehicule(LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-999")
                        .setDateDebut("2026-12-20")
                        .setDateFin("2026-12-22")
                        .build()));
        assertEquals(Status.Code.NOT_FOUND, notFound.getStatus().getCode());

        StatusRuntimeException invalidDates = assertThrows(StatusRuntimeException.class,
                () -> blockingStub.libererVehicule(LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2026-12-25")
                        .setDateFin("2026-12-20")
                        .build()));
        assertEquals(Status.Code.INVALID_ARGUMENT, invalidDates.getStatus().getCode());
    }

    @Test
    void libererVehiculeShouldRemainConsistentUnderConcurrentBlockAndRelease() throws Exception {
        int cycles = 15;
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < cycles; i++) {
                final String resId = "RES-RACE-" + i;
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    try {
                        FlotteServiceGrpc.newBlockingStub(channel).bloquerVehicule(
                                BloquerVehiculeRequest.newBuilder()
                                        .setVehiculeId("VH-102")
                                        .setDateDebut("2027-02-01")
                                        .setDateFin("2027-02-05")
                                        .setReservationId(resId)
                                        .build());
                    } catch (StatusRuntimeException ex) {
                        assertEquals(Status.Code.FAILED_PRECONDITION, ex.getStatus().getCode());
                    }
                    return null;
                }));
                futures.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    LibererVehiculeResponse resp = FlotteServiceGrpc.newBlockingStub(channel).libererVehicule(
                            LibererVehiculeRequest.newBuilder()
                                    .setVehiculeId("VH-102")
                                    .setDateDebut("2027-02-01")
                                    .setDateFin("2027-02-05")
                                    .build());
                    assertTrue(resp.getSuccess());
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(10, TimeUnit.SECONDS);
            }
        }
        // Final deterministic release leaves VH-102 guaranteed available
        blockingStub.libererVehicule(LibererVehiculeRequest.newBuilder()
                .setVehiculeId("VH-102")
                .setDateDebut("2027-02-01")
                .setDateFin("2027-02-05")
                .build());
        assertTrue(blockingStub.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                .setVehiculeId("VH-102")
                .setDateDebut("2027-02-01")
                .setDateFin("2027-02-05")
                .build()).getDisponible());
    }
}
