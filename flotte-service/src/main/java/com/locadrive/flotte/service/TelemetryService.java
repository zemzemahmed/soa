package com.locadrive.flotte.service;

import com.locadrive.flotte.exception.InvalidFlotteRequestException;
import com.locadrive.flotte.exception.VehicleNotFoundException;
import com.locadrive.flotte.grpc.PositionResponse;
import com.locadrive.flotte.grpc.TelemetrieRequest;
import com.locadrive.flotte.model.VehiclePosition;
import com.locadrive.flotte.repository.PositionRepository;
import com.locadrive.flotte.repository.VehicleRepository;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Business service validating incoming GPS telemetry and managing live position subscriptions.
 */
public class TelemetryService {

    private static final double MIN_LATITUDE = -90.0;
    private static final double MAX_LATITUDE = 90.0;
    private static final double MIN_LONGITUDE = -180.0;
    private static final double MAX_LONGITUDE = 180.0;
    private static final double MAX_SPEED_KMH = 350.0;

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    private final VehicleRepository vehicleRepository;
    private final PositionRepository positionRepository;
    private final TelemetryHub telemetryHub;

    public TelemetryService(
            VehicleRepository vehicleRepository,
            PositionRepository positionRepository,
            TelemetryHub telemetryHub) {
        this.vehicleRepository = Objects.requireNonNull(vehicleRepository, "vehicleRepository must not be null");
        this.positionRepository = Objects.requireNonNull(positionRepository, "positionRepository must not be null");
        this.telemetryHub = Objects.requireNonNull(telemetryHub, "telemetryHub must not be null");
    }

    /**
     * Validates a single incoming GPS measurement, updates the vehicle's latest position,
     * and publishes it to active subscribers.
     */
    public VehiclePosition recordTelemetry(TelemetrieRequest request) {
        if (request == null) {
            throw new InvalidFlotteRequestException("La mesure de telemetrie ne peut pas etre nulle");
        }
        String vehiculeId = request.getVehiculeId();
        if (vehiculeId == null || vehiculeId.isBlank()) {
            throw new InvalidFlotteRequestException("Le champ vehiculeId est obligatoire dans la telemetrie");
        }
        String cleanVehicleId = vehiculeId.trim();
        if (!vehicleRepository.existsById(cleanVehicleId)) {
            throw new VehicleNotFoundException(cleanVehicleId);
        }

        double latitude = request.getLatitude();
        if (!Double.isFinite(latitude) || latitude < MIN_LATITUDE || latitude > MAX_LATITUDE) {
            throw new InvalidFlotteRequestException(
                    "Latitude invalide : " + latitude + " (attendu entre -90 et 90)");
        }

        double longitude = request.getLongitude();
        if (!Double.isFinite(longitude) || longitude < MIN_LONGITUDE || longitude > MAX_LONGITUDE) {
            throw new InvalidFlotteRequestException(
                    "Longitude invalide : " + longitude + " (attendu entre -180 et 180)");
        }

        double vitesse = request.getVitesse();
        if (!Double.isFinite(vitesse) || vitesse < 0.0 || vitesse > MAX_SPEED_KMH) {
            throw new InvalidFlotteRequestException(
                    "Vitesse invalide : " + vitesse + " km/h (attendu entre 0 et " + MAX_SPEED_KMH + ")");
        }

        double kilometrage = request.getKilometrage();
        if (!Double.isFinite(kilometrage) || kilometrage < 0.0) {
            throw new InvalidFlotteRequestException(
                    "Kilometrage invalide : " + kilometrage + " km (attendu >= 0)");
        }

        Instant timestamp = DateTimeParser.parseTelemetryTimestamp(request.getTimestamp());

        VehiclePosition position = new VehiclePosition(
                cleanVehicleId, latitude, longitude, vitesse, timestamp, kilometrage);
        telemetryHub.publish(position);

        log.debug("Position GPS enregistree : vehicule={}, lat={}, lon={}, vitesse={} km/h, km={}, ts={}",
                cleanVehicleId, latitude, longitude, vitesse, kilometrage, timestamp);
        return position;
    }

    /**
     * Verifies vehicle existence and subscribes the caller to live GPS updates for that vehicle.
     */
    public void subscribeToVehicle(String vehiculeId, StreamObserver<PositionResponse> responseObserver) {
        if (vehiculeId == null || vehiculeId.isBlank()) {
            throw new InvalidFlotteRequestException("Le champ vehiculeId est obligatoire pour suivre la position");
        }
        String cleanVehicleId = vehiculeId.trim();
        if (!vehicleRepository.existsById(cleanVehicleId)) {
            throw new VehicleNotFoundException(cleanVehicleId);
        }
        telemetryHub.subscribe(cleanVehicleId, responseObserver);
    }

    public Optional<VehiclePosition> findLatestPosition(String vehiculeId) {
        return positionRepository.findLatestPosition(vehiculeId);
    }

    public TelemetryHub getTelemetryHub() {
        return telemetryHub;
    }
}
