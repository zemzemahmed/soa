package com.locadrive.reservation.client;

import com.locadrive.flotte.grpc.BloquerVehiculeRequest;
import com.locadrive.flotte.grpc.BloquerVehiculeResponse;
import com.locadrive.flotte.grpc.DisponibiliteRequest;
import com.locadrive.flotte.grpc.DisponibiliteResponse;
import com.locadrive.flotte.grpc.FlotteServiceGrpc;
import com.locadrive.flotte.grpc.LibererVehiculeRequest;
import com.locadrive.flotte.grpc.LibererVehiculeResponse;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Reusable gRPC client for {@code reservation-service} to query vehicle availability
 * and atomically block vehicles in {@code flotte-service}.
 */
public class ReservationFlotteGrpcClient implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(ReservationFlotteGrpcClient.class);

    private final ManagedChannel channel;
    private final boolean ownsChannel;
    private final Duration defaultDeadline;
    private final Duration shutdownTimeout;

    public ReservationFlotteGrpcClient(FlotteGrpcClientConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        // Disable automatic retries so non-idempotent or state-mutating operations are never silently retried.
        this.channel = Grpc.newChannelBuilderForAddress(
                        config.host(), config.port(), InsecureChannelCredentials.create())
                .disableRetry()
                .build();
        this.ownsChannel = true;
        this.defaultDeadline = config.defaultDeadline();
        this.shutdownTimeout = config.shutdownTimeout();
    }

    public ReservationFlotteGrpcClient(ManagedChannel channel) {
        this(channel, FlotteGrpcClientConfig.DEFAULT_DEADLINE, FlotteGrpcClientConfig.DEFAULT_SHUTDOWN_TIMEOUT);
    }

    public ReservationFlotteGrpcClient(
            ManagedChannel channel,
            Duration defaultDeadline,
            Duration shutdownTimeout) {
        this.channel = Objects.requireNonNull(channel, "channel must not be null");
        this.ownsChannel = false;
        this.defaultDeadline = validatePositive(defaultDeadline, "defaultDeadline");
        this.shutdownTimeout = validatePositive(shutdownTimeout, "shutdownTimeout");
    }

    /**
     * Calls {@code FlotteService.VerifierDisponibilite} using the configured default deadline.
     */
    public AvailabilityResult verifierDisponibilite(String vehiculeId, String dateDebut, String dateFin) {
        return verifierDisponibilite(vehiculeId, dateDebut, dateFin, defaultDeadline);
    }

    /**
     * Calls {@code FlotteService.VerifierDisponibilite} with an explicit per-call deadline.
     */
    public AvailabilityResult verifierDisponibilite(
            String vehiculeId,
            String dateDebut,
            String dateFin,
            Duration deadline) {
        requireNonNullArg(vehiculeId, "vehiculeId");
        requireNonNullArg(dateDebut, "dateDebut");
        requireNonNullArg(dateFin, "dateFin");
        Duration effectiveDeadline = validatePositive(deadline, "deadline");

        DisponibiliteRequest request = DisponibiliteRequest.newBuilder()
                .setVehiculeId(vehiculeId)
                .setDateDebut(dateDebut)
                .setDateFin(dateFin)
                .build();

        try {
            DisponibiliteResponse response = newBlockingStubWithDeadline(effectiveDeadline)
                    .verifierDisponibilite(request);
            return new AvailabilityResult(
                    response.getVehiculeId(),
                    response.getDisponible(),
                    response.getMessage());
        } catch (StatusRuntimeException ex) {
            throw translateException("VerifierDisponibilite", ex);
        }
    }

    /**
     * Calls {@code FlotteService.BloquerVehicule} using the configured default deadline.
     */
    public BlockResult bloquerVehicule(
            String vehiculeId,
            String dateDebut,
            String dateFin,
            String reservationId) {
        return bloquerVehicule(vehiculeId, dateDebut, dateFin, reservationId, defaultDeadline);
    }

    /**
     * Calls {@code FlotteService.BloquerVehicule} with an explicit per-call deadline.
     */
    public BlockResult bloquerVehicule(
            String vehiculeId,
            String dateDebut,
            String dateFin,
            String reservationId,
            Duration deadline) {
        requireNonNullArg(vehiculeId, "vehiculeId");
        requireNonNullArg(dateDebut, "dateDebut");
        requireNonNullArg(dateFin, "dateFin");
        requireNonNullArg(reservationId, "reservationId");
        Duration effectiveDeadline = validatePositive(deadline, "deadline");

        BloquerVehiculeRequest request = BloquerVehiculeRequest.newBuilder()
                .setVehiculeId(vehiculeId)
                .setDateDebut(dateDebut)
                .setDateFin(dateFin)
                .setReservationId(reservationId)
                .build();

        try {
            BloquerVehiculeResponse response = newBlockingStubWithDeadline(effectiveDeadline)
                    .bloquerVehicule(request);
            return new BlockResult(response.getSuccess(), response.getMessage());
        } catch (StatusRuntimeException ex) {
            throw translateException("BloquerVehicule", ex);
        }
    }

    /**
     * Calls {@code FlotteService.LibererVehicule} using the configured default deadline.
     */
    public ReleaseResult libererVehicule(
            String vehiculeId,
            String dateDebut,
            String dateFin,
            String reservationId) {
        return libererVehicule(vehiculeId, dateDebut, dateFin, reservationId, defaultDeadline);
    }

    /**
     * Calls {@code FlotteService.LibererVehicule} with an explicit per-call deadline.
     */
    public ReleaseResult libererVehicule(
            String vehiculeId,
            String dateDebut,
            String dateFin,
            String reservationId,
            Duration deadline) {
        requireNonNullArg(vehiculeId, "vehiculeId");
        requireNonNullArg(dateDebut, "dateDebut");
        requireNonNullArg(dateFin, "dateFin");
        Duration effectiveDeadline = validatePositive(deadline, "deadline");

        LibererVehiculeRequest request = LibererVehiculeRequest.newBuilder()
                .setVehiculeId(vehiculeId)
                .setDateDebut(dateDebut)
                .setDateFin(dateFin)
                .setReservationId(reservationId == null ? "" : reservationId)
                .build();

        try {
            LibererVehiculeResponse response = newBlockingStubWithDeadline(effectiveDeadline)
                    .libererVehicule(request);
            return new ReleaseResult(response.getSuccess(), response.getMessage(), response.getBlocsLiberes());
        } catch (StatusRuntimeException ex) {
            throw translateException("LibererVehicule", ex);
        }
    }

    /**
     * Gracefully shuts down the underlying gRPC channel if owned by this client instance.
     */
    public void shutdown() {
        if (!ownsChannel) {
            return;
        }
        channel.shutdown();
        try {
            if (!channel.awaitTermination(shutdownTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("Arret force du canal gRPC apres expiration de {} ms", shutdownTimeout.toMillis());
                channel.shutdownNow();
                channel.awaitTermination(shutdownTimeout.toMillis(), TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            channel.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        shutdown();
    }

    private FlotteServiceGrpc.FlotteServiceBlockingStub newBlockingStubWithDeadline(Duration deadline) {
        return FlotteServiceGrpc.newBlockingStub(channel)
                .withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static FlotteClientException translateException(String operation, StatusRuntimeException ex) {
        Status.Code code = ex.getStatus().getCode();
        String description = ex.getStatus().getDescription();
        FlotteClientErrorType errorType = FlotteClientErrorType.fromGrpcCode(code);
        String msg = "Echec RPC " + operation + " [" + code + "]"
                + (description != null && !description.isBlank() ? " : " + description : "");
        log.warn(msg);
        return new FlotteClientException(errorType, code, msg, ex);
    }

    private static void requireNonNullArg(String value, String fieldName) {
        if (value == null) {
            throw new FlotteClientException(
                    FlotteClientErrorType.INVALID_REQUEST,
                    Status.Code.INVALID_ARGUMENT,
                    "Le parametre " + fieldName + " ne peut pas etre null");
        }
    }

    private static Duration validatePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name + " must not be null");
        if (duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }
}
