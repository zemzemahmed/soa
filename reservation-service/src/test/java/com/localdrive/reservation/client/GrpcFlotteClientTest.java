package com.localdrive.reservation.client;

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

import java.time.LocalDate;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GrpcFlotteClientTest {

    private Server server;
    private ManagedChannel channel;
    private GrpcFlotteClient client;
    private AtomicReference<BloquerVehiculeRequest> lastBlockRequest;
    private AtomicReference<LibererVehiculeRequest> lastReleaseRequest;

    @BeforeEach
    void setUp() throws Exception {
        lastBlockRequest = new AtomicReference<>();
        lastReleaseRequest = new AtomicReference<>();
        String serverName = InProcessServerBuilder.generateName();

        FlotteServiceGrpc.FlotteServiceImplBase fakeFlotte = new FlotteServiceGrpc.FlotteServiceImplBase() {
            @Override
            public void verifierDisponibilite(
                    DisponibiliteRequest request,
                    StreamObserver<DisponibiliteResponse> responseObserver) {
                switch (request.getVehiculeId()) {
                    case "VH-NOT-FOUND" -> responseObserver.onError(
                            Status.NOT_FOUND.withDescription("Unknown vehicle").asRuntimeException());
                    case "VH-BUSY" -> {
                        responseObserver.onNext(DisponibiliteResponse.newBuilder()
                                .setVehiculeId(request.getVehiculeId())
                                .setDisponible(false)
                                .setMessage("Already booked")
                                .build());
                        responseObserver.onCompleted();
                    }
                    case "VH-TIMEOUT" -> {
                        try {
                            Thread.sleep(300);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        responseObserver.onNext(DisponibiliteResponse.newBuilder()
                                .setVehiculeId(request.getVehiculeId())
                                .setDisponible(true)
                                .build());
                        responseObserver.onCompleted();
                    }
                    default -> {
                        responseObserver.onNext(DisponibiliteResponse.newBuilder()
                                .setVehiculeId(request.getVehiculeId())
                                .setDisponible(true)
                                .setMessage("Available")
                                .build());
                        responseObserver.onCompleted();
                    }
                }
            }

            @Override
            public void bloquerVehicule(
                    BloquerVehiculeRequest request,
                    StreamObserver<BloquerVehiculeResponse> responseObserver) {
                lastBlockRequest.set(request);
                if ("VH-BUSY".equals(request.getVehiculeId())) {
                    responseObserver.onError(
                            Status.FAILED_PRECONDITION.withDescription("Overlap").asRuntimeException());
                    return;
                }
                if (request.getReservationId().isBlank()) {
                    responseObserver.onError(
                            Status.INVALID_ARGUMENT.withDescription("reservationId required").asRuntimeException());
                    return;
                }
                responseObserver.onNext(BloquerVehiculeResponse.newBuilder()
                        .setSuccess(true)
                        .setMessage("Blocked")
                        .build());
                responseObserver.onCompleted();
            }

            @Override
            public void libererVehicule(
                    LibererVehiculeRequest request,
                    StreamObserver<LibererVehiculeResponse> responseObserver) {
                lastReleaseRequest.set(request);
                if ("VH-DOWN".equals(request.getVehiculeId())) {
                    responseObserver.onError(Status.UNAVAILABLE.withDescription("flotte down").asRuntimeException());
                    return;
                }
                if ("VH-TIMEOUT".equals(request.getVehiculeId())) {
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                responseObserver.onNext(LibererVehiculeResponse.newBuilder()
                        .setSuccess(true)
                        .setBlocsLiberes(1)
                        .setMessage("Released")
                        .build());
                responseObserver.onCompleted();
            }
        };

        server = InProcessServerBuilder.forName(serverName)
                .addService(fakeFlotte)
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName).build();
        client = new GrpcFlotteClient(channel, 100L);
    }

    @AfterEach
    void tearDown() throws Exception {
        channel.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
        server.shutdownNow().awaitTermination(2, TimeUnit.SECONDS);
    }

    @Test
    void verifierDisponibiliteReturnsTrueAndFalseFromProtoFields() {
        assertThat(client.verifierDisponibilite("VH-101", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isTrue();
        assertThat(client.verifierDisponibilite("VH-BUSY", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isFalse();
    }

    @Test
    void bloquerVehiculeSendsReservationIdAndHandlesSuccess() {
        client.bloquerVehicule("VH-101", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22));
        BloquerVehiculeRequest sent = lastBlockRequest.get();
        assertThat(sent).isNotNull();
        assertThat(sent.getVehiculeId()).isEqualTo("VH-101");
        assertThat(sent.getDateDebut()).isEqualTo("2026-12-20");
        assertThat(sent.getDateFin()).isEqualTo("2026-12-22");
        assertThat(sent.getReservationId()).isNotBlank();
    }

    @Test
    void mapsNotFoundFailedPreconditionAndTimeout() {
        assertThatThrownBy(() -> client.verifierDisponibilite(
                "VH-NOT-FOUND", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isInstanceOf(VehiculeNotFoundException.class);

        assertThatThrownBy(() -> client.bloquerVehicule(
                "VH-BUSY", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isInstanceOf(VehiculeIndisponibleException.class);

        assertThatThrownBy(() -> client.verifierDisponibilite(
                "VH-TIMEOUT", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isInstanceOf(FlotteTimeoutException.class);
    }

    @Test
    void libererVehiculeSendsExpectedFieldsAndMapsErrors() {
        client.libererVehicule("VH-101", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22));
        LibererVehiculeRequest sent = lastReleaseRequest.get();
        assertThat(sent).isNotNull();
        assertThat(sent.getVehiculeId()).isEqualTo("VH-101");
        assertThat(sent.getDateDebut()).isEqualTo("2026-12-20");
        assertThat(sent.getDateFin()).isEqualTo("2026-12-22");

        assertThatThrownBy(() -> client.libererVehicule(
                "VH-DOWN", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isInstanceOf(FlotteUnavailableException.class);

        assertThatThrownBy(() -> client.libererVehicule(
                "VH-TIMEOUT", LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22)))
                .isInstanceOf(FlotteTimeoutException.class);
    }
}
