package com.locadrive.flotte.integration;

import com.locadrive.flotte.grpc.BloquerVehiculeRequest;
import com.locadrive.flotte.grpc.BloquerVehiculeResponse;
import com.locadrive.flotte.grpc.DisponibiliteRequest;
import com.locadrive.flotte.grpc.DisponibiliteResponse;
import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.LibererVehiculeRequest;
import com.locadrive.flotte.grpc.LibererVehiculeResponse;
import com.locadrive.flotte.grpc.PositionResponse;
import com.locadrive.flotte.grpc.SuivrePositionRequest;
import com.locadrive.flotte.grpc.TelemetrieRequest;
import com.locadrive.flotte.grpc.TelemetrieResponse;
import com.locadrive.flotte.model.Vehicle;
import com.locadrive.flotte.model.VehicleStatus;
import com.locadrive.flotte.repository.FlotteDataSourceFactory;
import com.locadrive.flotte.repository.JdbcPositionRepository;
import com.locadrive.flotte.repository.JdbcReservationBlockRepository;
import com.locadrive.flotte.repository.JdbcVehicleRepository;
import com.locadrive.flotte.server.FlotteGrpcServer;
import com.zaxxer.hikari.HikariDataSource;
import io.grpc.Context;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests verifying PostgreSQL/Flyway persistence, database-level exclusion constraints,
 * idempotency, release, and state durability across {@code flotte-service} server restarts.
 */
@Testcontainers(disabledWithoutDocker = true)
class JdbcFlottePersistenceTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("flotte")
            .withUsername("flotte")
            .withPassword("flotte");

    private static Map<String, String> dbEnv;

    @BeforeAll
    static void initMigration() {
        dbEnv = Map.of(
                "DB_URL", POSTGRES.getJdbcUrl(),
                "DB_USER", POSTGRES.getUsername(),
                "DB_PASSWORD", POSTGRES.getPassword());
        try (HikariDataSource ds = FlotteDataSourceFactory.createAndMigrate(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            assertNotNull(ds);
        }
    }

    @BeforeEach
    void cleanRuntimeTables() throws Exception {
        try (Connection conn = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement st = conn.createStatement()) {
            st.execute("TRUNCATE TABLE reservation_blocks, vehicle_positions");
        }
    }

    @Test
    void shouldSeedDefaultVehiclesMatchingInMemoryCatalog() {
        try (FlotteGrpcServer server = FlotteGrpcServer.createConfigured("127.0.0.1", 0, dbEnv)) {
            assertTrue(server.getVehicleRepository() instanceof JdbcVehicleRepository);
            assertTrue(server.getReservationBlockRepository() instanceof JdbcReservationBlockRepository);
            assertTrue(server.getPositionRepository() instanceof JdbcPositionRepository);

            List<Vehicle> vehicles = server.getVehicleRepository().findAll();
            assertEquals(3, vehicles.size());
            assertEquals(new Vehicle("VH-101", "214-TUN-4510", "Renault", "Clio 5", VehicleStatus.AVAILABLE),
                    server.getVehicleRepository().findById("VH-101").orElseThrow());
            assertEquals(new Vehicle("VH-102", "228-TUN-7821", "Peugeot", "208 GT", VehicleStatus.AVAILABLE),
                    server.getVehicleRepository().findById("VH-102").orElseThrow());
            assertEquals(new Vehicle("VH-103", "235-TUN-1194", "Dacia", "Duster", VehicleStatus.AVAILABLE),
                    server.getVehicleRepository().findById("VH-103").orElseThrow());
        }
    }

    @Test
    void shouldEnforceAtomicBlockingUnderConcurrencyWithPostgreSQLConstraint() throws Exception {
        try (FlotteGrpcServer server = FlotteGrpcServer.createConfigured("127.0.0.1", 0, dbEnv)) {
            server.start();
            ManagedChannel channel = Grpc.newChannelBuilderForAddress(
                    "127.0.0.1", server.getPort(), InsecureChannelCredentials.create()).build();
            try {
                FlotteServiceGrpc.FlotteServiceBlockingStub stub = FlotteServiceGrpc.newBlockingStub(channel);

                int threads = 8;
                CyclicBarrier barrier = new CyclicBarrier(threads);
                AtomicInteger successCount = new AtomicInteger();
                AtomicInteger failedPreconditionCount = new AtomicInteger();
                List<Future<Void>> futures = new ArrayList<>();

                try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
                    for (int i = 0; i < threads; i++) {
                        final String resId = "RES-PG-RACE-" + i;
                        Callable<Void> task = () -> {
                            barrier.await(5, TimeUnit.SECONDS);
                            try {
                                BloquerVehiculeResponse response = stub.bloquerVehicule(
                                        BloquerVehiculeRequest.newBuilder()
                                                .setVehiculeId("VH-101")
                                                .setDateDebut("2027-06-01")
                                                .setDateFin("2027-06-05")
                                                .setReservationId(resId)
                                                .build());
                                if (response.getSuccess()) {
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
                        };
                        futures.add(executor.submit(task));
                    }
                    for (Future<Void> f : futures) {
                        f.get(15, TimeUnit.SECONDS);
                    }
                }

                assertEquals(1, successCount.get(), "Un seul thread doit obtenir le verrou btree_gist");
                assertEquals(threads - 1, failedPreconditionCount.get());
                assertEquals(1, server.getReservationBlockRepository().findByVehiculeId("VH-101").size());

                // Back-to-back reservation ending/starting at exact boundary must be accepted by [) range
                BloquerVehiculeResponse backToBack = stub.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-101")
                        .setDateDebut("2027-06-05")
                        .setDateFin("2027-06-08")
                        .setReservationId("RES-PG-B2B")
                        .build());
                assertTrue(backToBack.getSuccess());
            } finally {
                channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void shouldSupportIdempotentReplayAndReleaseThenRebook() throws Exception {
        try (FlotteGrpcServer server = FlotteGrpcServer.createConfigured("127.0.0.1", 0, dbEnv)) {
            server.start();
            ManagedChannel channel = Grpc.newChannelBuilderForAddress(
                    "127.0.0.1", server.getPort(), InsecureChannelCredentials.create()).build();
            try {
                FlotteServiceGrpc.FlotteServiceBlockingStub stub = FlotteServiceGrpc.newBlockingStub(channel);

                BloquerVehiculeRequest request = BloquerVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2027-07-10")
                        .setDateFin("2027-07-14")
                        .setReservationId("RES-PG-IDEM-1")
                        .build();

                assertTrue(stub.bloquerVehicule(request).getSuccess());
                assertTrue(stub.bloquerVehicule(request).getSuccess());

                StatusRuntimeException conflict = assertThrows(StatusRuntimeException.class,
                        () -> stub.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                                .setVehiculeId("VH-102")
                                .setDateDebut("2027-07-20")
                                .setDateFin("2027-07-22")
                                .setReservationId("RES-PG-IDEM-1")
                                .build()));
                assertEquals(Status.Code.FAILED_PRECONDITION, conflict.getStatus().getCode());

                DisponibiliteResponse unavailable = stub.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2027-07-11")
                        .setDateFin("2027-07-13")
                        .build());
                assertFalse(unavailable.getDisponible());

                LibererVehiculeResponse release1 = stub.libererVehicule(LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2027-07-10")
                        .setDateFin("2027-07-14")
                        .setReservationId("RES-PG-IDEM-1")
                        .build());
                assertTrue(release1.getSuccess());
                assertEquals(1, release1.getBlocsLiberes());

                LibererVehiculeResponse release2 = stub.libererVehicule(LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2027-07-10")
                        .setDateFin("2027-07-14")
                        .setReservationId("RES-PG-IDEM-1")
                        .build());
                assertTrue(release2.getSuccess());
                assertEquals(0, release2.getBlocsLiberes());

                DisponibiliteResponse availableAgain = stub.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                        .setVehiculeId("VH-102")
                        .setDateDebut("2027-07-10")
                        .setDateFin("2027-07-14")
                        .build());
                assertTrue(availableAgain.getDisponible());

                assertTrue(stub.bloquerVehicule(request).getSuccess());
            } finally {
                channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void shouldPreserveBlocksAndLatestPositionAcrossServerRestart() throws Exception {
        // 1. Start instance #1, block VH-103 and record latest GPS position, then stop server #1 completely.
        try (FlotteGrpcServer server1 = FlotteGrpcServer.createConfigured("127.0.0.1", 0, dbEnv)) {
            server1.start();
            ManagedChannel channel1 = Grpc.newChannelBuilderForAddress(
                    "127.0.0.1", server1.getPort(), InsecureChannelCredentials.create()).build();
            try {
                FlotteServiceGrpc.FlotteServiceBlockingStub blocking1 = FlotteServiceGrpc.newBlockingStub(channel1);
                FlotteServiceGrpc.FlotteServiceStub async1 = FlotteServiceGrpc.newStub(channel1);

                assertTrue(blocking1.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-103")
                        .setDateDebut("2027-08-01")
                        .setDateFin("2027-08-05")
                        .setReservationId("RES-PG-PERSIST")
                        .build()).getSuccess());

                CountDownLatch telemetryDone = new CountDownLatch(1);
                AtomicReference<TelemetrieResponse> telemetrySummary = new AtomicReference<>();
                StreamObserver<TelemetrieRequest> sender = async1.envoyerTelemetrie(new StreamObserver<>() {
                    @Override
                    public void onNext(TelemetrieResponse value) {
                        telemetrySummary.set(value);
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
                sender.onNext(TelemetrieRequest.newBuilder()
                        .setVehiculeId("VH-103")
                        .setLatitude(36.8065)
                        .setLongitude(10.1815)
                        .setVitesse(72.5)
                        .setKilometrage(4210.75)
                        .setTimestamp(Instant.parse("2027-08-01T10:00:00Z").toString())
                        .build());
                sender.onCompleted();

                assertTrue(telemetryDone.await(5, TimeUnit.SECONDS));
                assertNotNull(telemetrySummary.get());
                assertTrue(telemetrySummary.get().getSuccess());
                assertEquals(1, telemetrySummary.get().getNombreMesuresRecues());
            } finally {
                channel1.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
            }
        }

        // 2. Start brand new instance #2 against the same PostgreSQL DB and verify state survived.
        try (FlotteGrpcServer server2 = FlotteGrpcServer.createConfigured("127.0.0.1", 0, dbEnv)) {
            server2.start();
            ManagedChannel channel2 = Grpc.newChannelBuilderForAddress(
                    "127.0.0.1", server2.getPort(), InsecureChannelCredentials.create()).build();
            try {
                FlotteServiceGrpc.FlotteServiceBlockingStub blocking2 = FlotteServiceGrpc.newBlockingStub(channel2);
                FlotteServiceGrpc.FlotteServiceStub async2 = FlotteServiceGrpc.newStub(channel2);

                DisponibiliteResponse availability = blocking2.verifierDisponibilite(DisponibiliteRequest.newBuilder()
                        .setVehiculeId("VH-103")
                        .setDateDebut("2027-08-02")
                        .setDateFin("2027-08-04")
                        .build());
                assertFalse(availability.getDisponible(),
                        "Le bloc PostgreSQL doit survivre au redemarrage de flotte-service");

                StatusRuntimeException overlapAfterRestart = assertThrows(StatusRuntimeException.class,
                        () -> blocking2.bloquerVehicule(BloquerVehiculeRequest.newBuilder()
                                .setVehiculeId("VH-103")
                                .setDateDebut("2027-08-02")
                                .setDateFin("2027-08-04")
                                .setReservationId("RES-PG-AFTER-RESTART")
                                .build()));
                assertEquals(Status.Code.FAILED_PRECONDITION, overlapAfterRestart.getStatus().getCode());

                CountDownLatch initialPositionLatch = new CountDownLatch(1);
                AtomicReference<PositionResponse> initialPosition = new AtomicReference<>();
                try (Context.CancellableContext ctx = Context.current().withCancellation()) {
                    ctx.run(() -> async2.suivrePosition(
                            SuivrePositionRequest.newBuilder().setVehiculeId("VH-103").build(),
                            new StreamObserver<>() {
                                @Override
                                public void onNext(PositionResponse value) {
                                    initialPosition.set(value);
                                    initialPositionLatch.countDown();
                                }

                                @Override
                                public void onError(Throwable t) {
                                }

                                @Override
                                public void onCompleted() {
                                }
                            }));
                    assertTrue(initialPositionLatch.await(5, TimeUnit.SECONDS));
                    ctx.cancel(null);
                }
                assertEquals(36.8065, initialPosition.get().getLatitude(), 0.0001);
                assertEquals(10.1815, initialPosition.get().getLongitude(), 0.0001);
                assertEquals(72.5, initialPosition.get().getVitesse(), 0.0001);
                assertEquals(4210.75, initialPosition.get().getKilometrage(), 0.0001);

                LibererVehiculeResponse released = blocking2.libererVehicule(LibererVehiculeRequest.newBuilder()
                        .setVehiculeId("VH-103")
                        .setDateDebut("2027-08-01")
                        .setDateFin("2027-08-05")
                        .build());
                assertTrue(released.getSuccess());
                assertEquals(1, released.getBlocsLiberes());
            } finally {
                channel2.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
            }
        }
    }
}
