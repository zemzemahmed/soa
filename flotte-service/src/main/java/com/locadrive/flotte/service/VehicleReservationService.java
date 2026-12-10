package com.locadrive.flotte.service;

import com.locadrive.flotte.exception.InvalidFlotteRequestException;
import com.locadrive.flotte.exception.VehicleNotFoundException;
import com.locadrive.flotte.exception.VehicleUnavailableException;
import com.locadrive.flotte.model.ReservationBlock;
import com.locadrive.flotte.model.Vehicle;
import com.locadrive.flotte.repository.ReservationBlockRepository;
import com.locadrive.flotte.repository.ReservationBlockRepository.BlockAttemptResult;
import com.locadrive.flotte.repository.VehicleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Business service handling vehicle availability checks and atomic, idempotent reservation blocking.
 */
public class VehicleReservationService {

    private static final Logger log = LoggerFactory.getLogger(VehicleReservationService.class);

    private final VehicleRepository vehicleRepository;
    private final ReservationBlockRepository reservationBlockRepository;
    private final Clock clock;

    public VehicleReservationService(
            VehicleRepository vehicleRepository,
            ReservationBlockRepository reservationBlockRepository) {
        this(vehicleRepository, reservationBlockRepository, Clock.systemUTC());
    }

    public VehicleReservationService(
            VehicleRepository vehicleRepository,
            ReservationBlockRepository reservationBlockRepository,
            Clock clock) {
        this.vehicleRepository = Objects.requireNonNull(vehicleRepository, "vehicleRepository must not be null");
        this.reservationBlockRepository = Objects.requireNonNull(
                reservationBlockRepository, "reservationBlockRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Checks whether a vehicle is available for the requested date range.
     * Unavailability is returned as a normal decision with {@code disponible = false}.
     */
    public AvailabilityDecision verifierDisponibilite(String vehiculeId, String dateDebutRaw, String dateFinRaw) {
        String cleanVehicleId = requireNonBlank(vehiculeId, "vehiculeId");
        DateTimeParser.DateRange range = DateTimeParser.parseAndValidateRange(dateDebutRaw, dateFinRaw);

        Vehicle vehicle = vehicleRepository.findById(cleanVehicleId)
                .orElseThrow(() -> new VehicleNotFoundException(cleanVehicleId));

        if (!vehicle.isOperational()) {
            String reason = "Vehicule " + cleanVehicleId + " indisponible (statut : " + vehicle.status() + ")";
            log.info("Disponibilite verifiee : {} -> false ({})", cleanVehicleId, vehicle.status());
            return new AvailabilityDecision(cleanVehicleId, false, reason);
        }

        boolean overlapping = reservationBlockRepository.hasOverlappingBlock(
                cleanVehicleId, range.start(), range.end());
        if (overlapping) {
            String reason = "Vehicule " + cleanVehicleId + " indisponible pour la periode demandee";
            log.info("Disponibilite verifiee : {} [{} -> {}] -> false (chevauchement)",
                    cleanVehicleId, range.start(), range.end());
            return new AvailabilityDecision(cleanVehicleId, false, reason);
        }

        String okMessage = "Vehicule " + cleanVehicleId + " disponible pour la periode demandee";
        log.info("Disponibilite verifiee : {} [{} -> {}] -> true", cleanVehicleId, range.start(), range.end());
        return new AvailabilityDecision(cleanVehicleId, true, okMessage);
    }

    /**
     * Atomically verifies vehicle existence/status/non-overlap and creates a reservation block,
     * remaining idempotent when the exact same {@code reservationId} is replayed.
     */
    public BlockAttemptResult bloquerVehicule(
            String vehiculeId,
            String dateDebutRaw,
            String dateFinRaw,
            String reservationId) {
        String cleanVehicleId = requireNonBlank(vehiculeId, "vehiculeId");
        String cleanReservationId = requireNonBlank(reservationId, "reservationId");
        DateTimeParser.DateRange range = DateTimeParser.parseAndValidateRange(dateDebutRaw, dateFinRaw);

        Vehicle vehicle = vehicleRepository.findById(cleanVehicleId)
                .orElseThrow(() -> new VehicleNotFoundException(cleanVehicleId));

        if (!vehicle.isOperational()) {
            throw new VehicleUnavailableException(
                    "Impossible de bloquer le vehicule " + cleanVehicleId + " (statut : " + vehicle.status() + ")");
        }

        ReservationBlock candidate = new ReservationBlock(
                cleanReservationId,
                cleanVehicleId,
                range.start(),
                range.end(),
                Instant.now(clock));

        BlockAttemptResult result = reservationBlockRepository.createBlockAtomically(candidate);
        if (!result.isSuccess()) {
            log.warn("Blocage refuse pour vehicule={}, reservation={} : {}",
                    cleanVehicleId, cleanReservationId, result.message());
            throw new VehicleUnavailableException(result.message());
        }

        log.info("Blocage reussi ({}) : vehicule={}, reservation={}, periode=[{} -> {}]",
                result.outcome(), cleanVehicleId, cleanReservationId, range.start(), range.end());
        return result;
    }

    /**
     * Domain outcome of releasing vehicle reservation blocks.
     */
    public record ReleaseDecision(boolean success, int blocsLiberes, String message) {
    }

    /**
     * Idempotently releases reservation block(s) matching the vehicle and exact period
     * (and reservationId if non-blank).
     */
    public ReleaseDecision libererVehicule(
            String vehiculeId,
            String dateDebutRaw,
            String dateFinRaw,
            String reservationId) {
        String cleanVehicleId = requireNonBlank(vehiculeId, "vehiculeId");
        DateTimeParser.DateRange range = DateTimeParser.parseAndValidateRange(dateDebutRaw, dateFinRaw);

        vehicleRepository.findById(cleanVehicleId)
                .orElseThrow(() -> new VehicleNotFoundException(cleanVehicleId));

        int released = reservationBlockRepository.releaseBlocks(
                cleanVehicleId, range.start(), range.end(), reservationId);

        String message = released > 0
                ? "Vehicule " + cleanVehicleId + " libere (" + released + " bloc(s) supprime(s))"
                : "Aucun bloc correspondant a liberer pour le vehicule " + cleanVehicleId + " (idempotent)";
        log.info("Liberation vehicule={} [{} -> {}], reservation={} : blocsLiberes={}",
                cleanVehicleId, range.start(), range.end(),
                (reservationId == null || reservationId.isBlank()) ? "<periode>" : reservationId.trim(),
                released);
        return new ReleaseDecision(true, released, message);
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new InvalidFlotteRequestException("Le champ " + fieldName + " est obligatoire");
        }
        return value.trim();
    }
}
