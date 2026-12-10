package com.locadrive.flotte.grpc;

import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.repository.ReservationBlockRepository.BlockAttemptResult;
import com.locadrive.flotte.service.AvailabilityDecision;
import com.locadrive.flotte.service.TelemetryService;
import com.locadrive.flotte.service.VehicleReservationService;
import io.grpc.Context;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * gRPC transport layer implementing the four RPC operations of {@link FlotteServiceGrpc}.
 * Delegates all business rules and persistence to {@link VehicleReservationService} and {@link TelemetryService}.
 */
public class FlotteServiceImpl extends FlotteServiceGrpc.FlotteServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(FlotteServiceImpl.class);

    private final VehicleReservationService reservationService;
    private final TelemetryService telemetryService;

    public FlotteServiceImpl(
            VehicleReservationService reservationService,
            TelemetryService telemetryService) {
        this.reservationService = Objects.requireNonNull(reservationService, "reservationService must not be null");
        this.telemetryService = Objects.requireNonNull(telemetryService, "telemetryService must not be null");
    }

    @Override
    public void verifierDisponibilite(
            DisponibiliteRequest request,
            StreamObserver<DisponibiliteResponse> responseObserver) {
        log.info("RPC VerifierDisponibilite recu : vehicule={}, debut={}, fin={}",
                request.getVehiculeId(), request.getDateDebut(), request.getDateFin());
        try {
            AvailabilityDecision decision = reservationService.verifierDisponibilite(
                    request.getVehiculeId(),
                    request.getDateDebut(),
                    request.getDateFin());

            if (Context.current().isCancelled()) {
                log.warn("RPC VerifierDisponibilite annule/deadline depassee avant reponse");
                return;
            }

            DisponibiliteResponse response = DisponibiliteResponse.newBuilder()
                    .setVehiculeId(decision.vehiculeId())
                    .setDisponible(decision.disponible())
                    .setMessage(decision.message())
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Throwable ex) {
            if (!Context.current().isCancelled()) {
                responseObserver.onError(FlotteExceptionMapper.toStatusRuntimeException(ex));
            }
        }
    }

    @Override
    public void bloquerVehicule(
            BloquerVehiculeRequest request,
            StreamObserver<BloquerVehiculeResponse> responseObserver) {
        log.info("RPC BloquerVehicule recu : vehicule={}, reservation={}, debut={}, fin={}",
                request.getVehiculeId(), request.getReservationId(),
                request.getDateDebut(), request.getDateFin());
        try {
            BlockAttemptResult result = reservationService.bloquerVehicule(
                    request.getVehiculeId(),
                    request.getDateDebut(),
                    request.getDateFin(),
                    request.getReservationId());

            if (Context.current().isCancelled()) {
                log.warn("RPC BloquerVehicule annule/deadline depassee avant reponse");
                return;
            }

            BloquerVehiculeResponse response = BloquerVehiculeResponse.newBuilder()
                    .setSuccess(result.isSuccess())
                    .setMessage(result.message())
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Throwable ex) {
            if (!Context.current().isCancelled()) {
                responseObserver.onError(FlotteExceptionMapper.toStatusRuntimeException(ex));
            }
        }
    }

    @Override
    public void libererVehicule(
            LibererVehiculeRequest request,
            StreamObserver<LibererVehiculeResponse> responseObserver) {
        log.info("RPC LibererVehicule recu : vehicule={}, reservation={}, debut={}, fin={}",
                request.getVehiculeId(), request.getReservationId(),
                request.getDateDebut(), request.getDateFin());
        try {
            VehicleReservationService.ReleaseDecision decision = reservationService.libererVehicule(
                    request.getVehiculeId(),
                    request.getDateDebut(),
                    request.getDateFin(),
                    request.getReservationId());

            if (Context.current().isCancelled()) {
                log.warn("RPC LibererVehicule annule/deadline depassee avant reponse");
                return;
            }

            LibererVehiculeResponse response = LibererVehiculeResponse.newBuilder()
                    .setSuccess(decision.success())
                    .setMessage(decision.message())
                    .setBlocsLiberes(decision.blocsLiberes())
                    .build();
            responseObserver.onNext(response);
            responseObserver.onCompleted();
        } catch (Throwable ex) {
            if (!Context.current().isCancelled()) {
                responseObserver.onError(FlotteExceptionMapper.toStatusRuntimeException(ex));
            }
        }
    }

    @Override
    public StreamObserver<TelemetrieRequest> envoyerTelemetrie(
            StreamObserver<TelemetrieResponse> responseObserver) {
        log.info("Ouverture d'un flux client EnvoyerTelemetrie");

        AtomicLong receivedCount = new AtomicLong(0);
        AtomicBoolean terminated = new AtomicBoolean(false);
        AtomicReference<String> lastVehicleId = new AtomicReference<>("inconnu");

        return new StreamObserver<>() {
            @Override
            public void onNext(TelemetrieRequest request) {
                if (terminated.get() || Context.current().isCancelled()) {
                    return;
                }
                try {
                    VehiclePosition position = telemetryService.recordTelemetry(request);
                    receivedCount.incrementAndGet();
                    lastVehicleId.set(position.vehiculeId());
                } catch (Throwable ex) {
                    if (terminated.compareAndSet(false, true)) {
                        responseObserver.onError(FlotteExceptionMapper.toStatusRuntimeException(ex));
                    }
                }
            }

            @Override
            public void onError(Throwable t) {
                if (terminated.compareAndSet(false, true)) {
                    log.warn("Flux EnvoyerTelemetrie interrompu par le client (vehicule={}, mesuresRecues={}) : {}",
                            lastVehicleId.get(), receivedCount.get(), t.getMessage());
                }
            }

            @Override
            public void onCompleted() {
                if (terminated.compareAndSet(false, true)) {
                    if (Context.current().isCancelled()) {
                        log.warn("Flux EnvoyerTelemetrie annule avant envoi du resume");
                        return;
                    }
                    long count = receivedCount.get();
                    String msg = "Telemetrie traitee avec succes pour "
                            + lastVehicleId.get() + " (" + count + " mesure(s) recue(s))";
                    log.info("Fermeture flux EnvoyerTelemetrie : {}", msg);

                    TelemetrieResponse summary = TelemetrieResponse.newBuilder()
                            .setSuccess(true)
                            .setNombreMesuresRecues(count)
                            .setMessage(msg)
                            .build();
                    responseObserver.onNext(summary);
                    responseObserver.onCompleted();
                }
            }
        };
    }

    @Override
    public void suivrePosition(
            SuivrePositionRequest request,
            StreamObserver<PositionResponse> responseObserver) {
        log.info("RPC SuivrePosition recu pour vehicule={}", request.getVehiculeId());
        try {
            telemetryService.subscribeToVehicle(request.getVehiculeId(), responseObserver);
        } catch (Throwable ex) {
            if (!Context.current().isCancelled()) {
                responseObserver.onError(FlotteExceptionMapper.toStatusRuntimeException(ex));
            }
        }
    }
}
