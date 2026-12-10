package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.ReservationBlock;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repository contract for managing vehicle reservation blocks and atomic overlap protection.
 * Designed so PostgreSQL (e.g. transactional locking or GIST exclusion constraints) can replace
 * the in-memory backend without modifying service or gRPC logic.
 */
public interface ReservationBlockRepository {

    enum Outcome {
        CREATED,
        IDEMPOTENT_REPLAY,
        OVERLAPPING_RESERVATION,
        RESERVATION_ID_CONFLICT
    }

    record BlockAttemptResult(Outcome outcome, ReservationBlock existingOrCreated, String message) {
        public boolean isSuccess() {
            return outcome == Outcome.CREATED || outcome == Outcome.IDEMPOTENT_REPLAY;
        }
    }

    List<ReservationBlock> findByVehiculeId(String vehiculeId);

    Optional<ReservationBlock> findByReservationId(String reservationId);

    boolean hasOverlappingBlock(String vehiculeId, Instant dateDebut, Instant dateFin);

    /**
     * Atomically verifies idempotency and non-overlap, then persists the block if valid.
     */
    BlockAttemptResult createBlockAtomically(ReservationBlock candidate);

    /**
     * Atomically releases block(s) matching the vehicle and exact period (and optional reservationId).
     */
    int releaseBlocks(String vehiculeId, Instant dateDebut, Instant dateFin, String reservationId);
}
