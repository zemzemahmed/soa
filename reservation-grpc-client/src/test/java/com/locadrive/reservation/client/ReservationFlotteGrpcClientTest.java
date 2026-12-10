package com.locadrive.reservation.client;

import com.locadrive.flotte.grpc.BloquerVehiculeRequest;
import com.locadrive.flotte.grpc.BloquerVehiculeResponse;
import com.locadrive.flotte.grpc.DisponibiliteRequest;
import com.locadrive.flotte.grpc.DisponibiliteResponse;
import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.LibererVehiculeRequest;
import com.locadrive.flotte.grpc.LibererVehiculeResponse;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservationFlotteGrpcClientTest {

    private Server server;
    private ManagedChannel channel;
    private ReservationFlotteGrpcClient client;
    private AtomicLong simulatedServerDelayMs;
    private AtomicInteger blockCallCounter;

    @BeforeEach
    void setUp() throws Exception {
        simulatedServerDelayMs = new AtomicLong(0);
        blockCallCounter = new AtomicInteger(0);

        String serverName = InProcessServerBuilder.generateName();
        FlotteServiceGrpc.FlotteServiceImplBase stubService = new FlotteServiceGrpc.FlotteServiceImplBase() {
            @Override
            public void verifierDisponibilite(
                    DisponibiliteRequest request,
                    StreamObserver<DisponibiliteResponse> responseObserver) {
                maybeDelay();
                if ("VH-404".equals(request.getVehiculeId())) {
                    responseObserver.onError(Status.NOT_FOUND.withDescription("Unknown vehicle").asRuntimeException());
                    return;
                }
                if ("bad-date".equals(request.getDateDebut())) {
                    responseObserver.onError(Status.INVALID_ARGUMENT.withDescription("Invalid date").asRuntimeException());
                    return;
                }
                boolean available = !"VH-BUSY".equals(request.getVehiculeId());
                responseObserver.onNext(DisponibiliteResponse.newBuilder()
                        .setVehiculeId(request.getVehiculeId())
                        .setDisponible(available)
                        .setMessage(available ? "Disponible" : "Indisponible")
                        .build());
                responseObserver.onCompleted();
            }

            @Override
            public void bloquerVehicule(
                    BloquerVehiculeRequest request,
                    StreamObserver<BloquerVehiculeResponse> responseObserver) {
                blockCallCounter.incrementAndGet();
                maybeDelay();
                if ("VH-OVERLAP".equals(request.getVehiculeId())) {
                    responseObserver.onError(Status.FAILED_PRECONDITION
                            .withDescription("Overlapping block")
                            .asRuntimeException());
                    return;
                }
                if ("VH-UNAVAIL".equals(request.getVehiculeId())) {
                    responseObserver.onError(Status.UNAVAILABLE
                            .withDescription("Transient failure")
                            .asRuntimeException());
                    return;
                }
                if ("VH-ERR".equals(request.getVehiculeId())) {
                    responseObserver.onError(Status.INTERNAL
                            .withDescription("Unexpected error")
                            .asRuntimeException());
                    return;
                }
                responseObserver.onNext(BloquerVehiculeResponse.newBuilder()
                        .setSuccess(true)
                        .setMessage("Bloque pour " + request.getReservationId())
                        .build());
                responseObserver.onCompleted();
            }

            @Override
            public void libererVehicule(
                    LibererVehiculeRequest request,
                    StreamObserver<LibererVehiculeResponse> responseObserver) {
                if ("VH-404".equals(request.getVehiculeId())) {
                    responseObserver.onError(Status.NOT_FOUND.withDescription("Unknown vehicle").asRuntimeException());
                    return;
                }
                responseObserver.onNext(LibererVehiculeResponse.newBuilder()
                        .setSuccess(true)
                        .setBlocsLiberes(1)
                        .setMessage("Libere")
                        .build());
                responseObserver.onCompleted();
            }

            private void maybeDelay() {
                long delay = simulatedServerDelayMs.get();
                if (delay > 0) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        };

        server = InProcessServerBuilder.forName(serverName)
                .addService(stubService)
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName)
                .build();
        client = new ReservationFlotteGrpcClient(channel, Duration.ofSeconds(2), Duration.ofSeconds(2));
    }

    @AfterEach
    void tearDown() throws Exception {
        client.close();
        channel.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(3, TimeUnit.SECONDS);
    }

    @Test
    void shouldReturnAvailableAndUnavailableResponses() {
        AvailabilityResult ok = client.verifierDisponibilite("VH-101", "2026-12-10", "2026-12-12");
        assertEquals("VH-101", ok.vehiculeId());
        assertTrue(ok.disponible());

        AvailabilityResult busy = client.verifierDisponibilite("VH-BUSY", "2026-12-10", "2026-12-12");
        assertEquals("VH-BUSY", busy.vehiculeId());
        assertFalse(busy.disponible());
    }

    @Test
    void shouldBlockVehicleSuccessfully() {
        BlockResult result = client.bloquerVehicule("VH-101", "2026-12-10", "2026-12-12", "RES-1");
        assertTrue(result.success());
        assertTrue(result.message().contains("RES-1"));
    }

    @Test
    void shouldMapGrpcErrorStatusesToTypedExceptions() {
        FlotteClientException notFound = assertThrows(FlotteClientException.class,
                () -> client.verifierDisponibilite("VH-404", "2026-12-10", "2026-12-12"));
        assertEquals(FlotteClientErrorType.VEHICLE_NOT_FOUND, notFound.getErrorType());
        assertEquals(Status.Code.NOT_FOUND, notFound.getGrpcStatusCode());

        FlotteClientException invalidArg = assertThrows(FlotteClientException.class,
                () -> client.verifierDisponibilite("VH-101", "bad-date", "2026-12-12"));
        assertEquals(FlotteClientErrorType.INVALID_REQUEST, invalidArg.getErrorType());
        assertEquals(Status.Code.INVALID_ARGUMENT, invalidArg.getGrpcStatusCode());

        FlotteClientException failedPrecond = assertThrows(FlotteClientException.class,
                () -> client.bloquerVehicule("VH-OVERLAP", "2026-12-10", "2026-12-12", "RES-2"));
        assertEquals(FlotteClientErrorType.VEHICLE_UNAVAILABLE_FOR_BLOCK, failedPrecond.getErrorType());
        assertEquals(Status.Code.FAILED_PRECONDITION, failedPrecond.getGrpcStatusCode());

        FlotteClientException internal = assertThrows(FlotteClientException.class,
                () -> client.bloquerVehicule("VH-ERR", "2026-12-10", "2026-12-12", "RES-3"));
        assertEquals(FlotteClientErrorType.INTERNAL_ERROR, internal.getErrorType());
        assertEquals(Status.Code.INTERNAL, internal.getGrpcStatusCode());
    }

    @Test
    void shouldFailWithDeadlineExceededWhenServerExceedsClientDeadline() {
        simulatedServerDelayMs.set(300);

        FlotteClientException ex = assertThrows(FlotteClientException.class,
                () -> client.verifierDisponibilite(
                        "VH-101", "2026-12-10", "2026-12-12", Duration.ofMillis(50)));

        assertEquals(FlotteClientErrorType.DEADLINE_EXCEEDED, ex.getErrorType());
        assertEquals(Status.Code.DEADLINE_EXCEEDED, ex.getGrpcStatusCode());
    }

    @Test
    void shouldNotAutomaticallyRetryBlockingCallWhenServerReturnsUnavailable() {
        FlotteClientException ex = assertThrows(FlotteClientException.class,
                () -> client.bloquerVehicule("VH-UNAVAIL", "2026-12-10", "2026-12-12", "RES-NO-RETRY"));

        assertEquals(FlotteClientErrorType.SERVICE_UNAVAILABLE, ex.getErrorType());
        assertEquals(1, blockCallCounter.get(), "Blocking RPC must not be automatically retried");
    }

    @Test
    void shouldThrowServiceUnavailableAndCloseCleanlyWhenPortIsClosed() throws Exception {
        int unusedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            unusedPort = socket.getLocalPort();
        }

        FlotteGrpcClientConfig config = new FlotteGrpcClientConfig(
                "localhost", unusedPort, Duration.ofSeconds(2), Duration.ofSeconds(2));
        try (ReservationFlotteGrpcClient tcpClient = new ReservationFlotteGrpcClient(config)) {
            FlotteClientException ex = assertThrows(FlotteClientException.class,
                    () -> tcpClient.verifierDisponibilite("VH-101", "2026-12-10", "2026-12-12"));
            assertEquals(FlotteClientErrorType.SERVICE_UNAVAILABLE, ex.getErrorType());
            assertEquals(Status.Code.UNAVAILABLE, ex.getGrpcStatusCode());
        }
    }

    @Test
    void shouldRejectNullArgumentsWithInvalidRequestException() {
        FlotteClientException ex = assertThrows(FlotteClientException.class,
                () -> client.bloquerVehicule("VH-101", "2026-12-10", "2026-12-12", null));
        assertEquals(FlotteClientErrorType.INVALID_REQUEST, ex.getErrorType());
    }

    @Test
    void shouldReleaseVehicleSuccessfully() {
        ReleaseResult res = client.libererVehicule("VH-101", "2026-12-10", "2026-12-12", "RES-1");
        assertTrue(res.success());
        assertEquals(1, res.blocsLiberes());
    }
}
