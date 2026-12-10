package com.localdrive.reservation.client;

import com.locadrive.flotte.grpc.BloquerVehiculeRequest;
import com.locadrive.flotte.grpc.BloquerVehiculeResponse;
import com.locadrive.flotte.grpc.DisponibiliteRequest;
import com.locadrive.flotte.grpc.DisponibiliteResponse;
import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.LibererVehiculeRequest;
import com.locadrive.flotte.grpc.LibererVehiculeResponse;
import com.localdrive.reservation.config.FlotteProperties;
import io.grpc.Channel;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Real flotte-service transport, active for every profile except "stub".
 * Uses gRPC stubs generated from {@code src/main/proto/flotte.proto}.
 */
@Component
@Profile("!stub")
public class GrpcFlotteClient implements FlotteClient {

    private static final Logger log = LoggerFactory.getLogger(GrpcFlotteClient.class);

    private final Channel channel;
    private final long deadlineMs;

    @Autowired
    public GrpcFlotteClient(ManagedChannel channel, FlotteProperties properties) {
        this((Channel) channel, properties.deadlineMs());
    }

    public GrpcFlotteClient(Channel channel, long deadlineMs) {
        this.channel = channel;
        this.deadlineMs = deadlineMs;
    }

    @Override
    public boolean verifierDisponibilite(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        DisponibiliteRequest request = DisponibiliteRequest.newBuilder()
                .setVehiculeId(vehiculeId == null ? "" : vehiculeId)
                .setDateDebut(dateDebut == null ? "" : dateDebut.toString())
                .setDateFin(dateFin == null ? "" : dateFin.toString())
                .build();

        try {
            DisponibiliteResponse response = newStubWithDeadline().verifierDisponibilite(request);
            return response.getDisponible();
        } catch (StatusRuntimeException ex) {
            throw mapException("VerifierDisponibilite", ex);
        }
    }

    @Override
    public void bloquerVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        BloquerVehiculeRequest request = BloquerVehiculeRequest.newBuilder()
                .setVehiculeId(vehiculeId == null ? "" : vehiculeId)
                .setDateDebut(dateDebut == null ? "" : dateDebut.toString())
                .setDateFin(dateFin == null ? "" : dateFin.toString())
                .setReservationId(UUID.randomUUID().toString())
                .build();

        try {
            BloquerVehiculeResponse response = newStubWithDeadline().bloquerVehicule(request);
            if (!response.getSuccess()) {
                throw new VehiculeIndisponibleException(
                        response.getMessage().isBlank()
                                ? "Vehicle could not be blocked in flotte-service"
                                : response.getMessage());
            }
        } catch (StatusRuntimeException ex) {
            throw mapException("BloquerVehicule", ex);
        }
    }

    @Override
    public void libererVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        LibererVehiculeRequest request = LibererVehiculeRequest.newBuilder()
                .setVehiculeId(vehiculeId == null ? "" : vehiculeId)
                .setDateDebut(dateDebut == null ? "" : dateDebut.toString())
                .setDateFin(dateFin == null ? "" : dateFin.toString())
                .build();

        try {
            LibererVehiculeResponse response = newStubWithDeadline().libererVehicule(request);
            if (!response.getSuccess()) {
                throw new FlotteUnavailableException(
                        response.getMessage().isBlank()
                                ? "Vehicle could not be released in flotte-service"
                                : response.getMessage());
            }
        } catch (StatusRuntimeException ex) {
            throw mapException("LibererVehicule", ex);
        }
    }

    private FlotteServiceGrpc.FlotteServiceBlockingStub newStubWithDeadline() {
        return FlotteServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS);
    }

    private RuntimeException mapException(String method, StatusRuntimeException ex) {
        Status.Code code = ex.getStatus().getCode();
        String description = ex.getStatus().getDescription();
        log.debug("flotte-service call {} failed with {}: {}", method, code, description);
        return switch (code) {
            case NOT_FOUND -> new VehiculeNotFoundException(
                    description != null ? description : "Vehicle not found in flotte-service");
            case FAILED_PRECONDITION -> new VehiculeIndisponibleException(
                    description != null ? description : "Vehicle is not available in flotte-service");
            case INVALID_ARGUMENT -> new IllegalArgumentException(
                    description != null ? description : "Invalid flotte-service request");
            case DEADLINE_EXCEEDED -> new FlotteTimeoutException("flotte-service deadline exceeded");
            case UNAVAILABLE, CANCELLED, INTERNAL, UNKNOWN -> new FlotteUnavailableException(
                    "flotte-service unavailable: " + description, ex);
            default -> new FlotteUnavailableException(
                    "flotte-service error " + code + ": " + description, ex);
        };
    }
}
