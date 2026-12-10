package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.ReservationBlock;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe in-memory implementation of {@link ReservationBlockRepository}.
 * Uses per-vehicle {@link ReentrantLock} instances to guarantee atomic availability checks
 * and reservation creation while allowing parallel requests across distinct vehicles.
 */
public class InMemoryReservationBlockRepository implements ReservationBlockRepository {

    private final ConcurrentHashMap<String, List<ReservationBlock>> blocksByVehicle = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReservationBlock> blocksByReservationId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReentrantLock> vehicleLocks = new ConcurrentHashMap<>();

    @Override
    public List<ReservationBlock> findByVehiculeId(String vehiculeId) {
        if (vehiculeId == null) {
            return List.of();
        }
        ReentrantLock lock = lockFor(vehiculeId);
        lock.lock();
        try {
            List<ReservationBlock> blocks = blocksByVehicle.get(vehiculeId);
            return blocks == null ? List.of() : List.copyOf(blocks);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Optional<ReservationBlock> findByReservationId(String reservationId) {
        if (reservationId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(blocksByReservationId.get(reservationId));
    }

    @Override
    public boolean hasOverlappingBlock(String vehiculeId, Instant dateDebut, Instant dateFin) {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(dateDebut, "dateDebut must not be null");
        Objects.requireNonNull(dateFin, "dateFin must not be null");

        ReentrantLock lock = lockFor(vehiculeId);
        lock.lock();
        try {
            List<ReservationBlock> blocks = blocksByVehicle.get(vehiculeId);
            if (blocks == null || blocks.isEmpty()) {
                return false;
            }
            for (ReservationBlock existing : blocks) {
                if (existing.overlaps(dateDebut, dateFin)) {
                    return true;
                }
            }
            return false;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public BlockAttemptResult createBlockAtomically(ReservationBlock candidate) {
        Objects.requireNonNull(candidate, "candidate must not be null");

        ReentrantLock lock = lockFor(candidate.vehiculeId());
        lock.lock();
        try {
            ReservationBlock existingById = blocksByReservationId.get(candidate.reservationId());
            if (existingById != null) {
                return evaluateIdempotency(candidate, existingById);
            }

            List<ReservationBlock> vehicleBlocks = blocksByVehicle.computeIfAbsent(
                    candidate.vehiculeId(),
                    ignored -> new ArrayList<>());

            for (ReservationBlock existing : vehicleBlocks) {
                if (existing.overlaps(candidate.dateDebut(), candidate.dateFin())) {
                    return new BlockAttemptResult(
                            Outcome.OVERLAPPING_RESERVATION,
                            existing,
                            "Chevauchement detecte pour le vehicule " + candidate.vehiculeId()
                                    + " (reservation existante : " + existing.reservationId() + ")");
                }
            }

            ReservationBlock racedById = blocksByReservationId.putIfAbsent(candidate.reservationId(), candidate);
            if (racedById != null) {
                return evaluateIdempotency(candidate, racedById);
            }

            vehicleBlocks.add(candidate);
            return new BlockAttemptResult(
                    Outcome.CREATED,
                    candidate,
                    "Vehicule " + candidate.vehiculeId() + " bloque pour la reservation " + candidate.reservationId());
        } finally {
            lock.unlock();
        }
    }

    @Override
    public int releaseBlocks(String vehiculeId, Instant dateDebut, Instant dateFin, String reservationId) {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(dateDebut, "dateDebut must not be null");
        Objects.requireNonNull(dateFin, "dateFin must not be null");

        String filterReservationId = (reservationId == null || reservationId.isBlank())
                ? null
                : reservationId.trim();

        ReentrantLock lock = lockFor(vehiculeId);
        lock.lock();
        try {
            List<ReservationBlock> vehicleBlocks = blocksByVehicle.get(vehiculeId);
            if (vehicleBlocks == null || vehicleBlocks.isEmpty()) {
                return 0;
            }
            int released = 0;
            Iterator<ReservationBlock> iterator = vehicleBlocks.iterator();
            while (iterator.hasNext()) {
                ReservationBlock block = iterator.next();
                boolean periodMatches = block.dateDebut().equals(dateDebut) && block.dateFin().equals(dateFin);
                boolean reservationMatches = filterReservationId == null
                        || block.reservationId().equals(filterReservationId);
                if (periodMatches && reservationMatches) {
                    iterator.remove();
                    blocksByReservationId.remove(block.reservationId(), block);
                    released++;
                }
            }
            return released;
        } finally {
            lock.unlock();
        }
    }

    private BlockAttemptResult evaluateIdempotency(ReservationBlock candidate, ReservationBlock existing) {
        if (existing.matchesBookingDetails(candidate.vehiculeId(), candidate.dateDebut(), candidate.dateFin())) {
            return new BlockAttemptResult(
                    Outcome.IDEMPOTENT_REPLAY,
                    existing,
                    "Reservation " + candidate.reservationId()
                            + " deja enregistree pour le vehicule " + candidate.vehiculeId() + " (idempotent)");
        }
        return new BlockAttemptResult(
                Outcome.RESERVATION_ID_CONFLICT,
                existing,
                "Conflit d'identifiant de reservation " + candidate.reservationId()
                        + " : deja associe a un autre creneau ou vehicule (" + existing.vehiculeId() + ")");
    }

    private ReentrantLock lockFor(String vehiculeId) {
        return vehicleLocks.computeIfAbsent(vehiculeId, ignored -> new ReentrantLock());
    }
}
