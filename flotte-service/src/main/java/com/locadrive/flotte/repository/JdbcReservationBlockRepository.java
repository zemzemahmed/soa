package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.ReservationBlock;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * PostgreSQL JDBC implementation of {@link ReservationBlockRepository}.
 * <p>
 * Atomicity and overlap prevention are enforced at the database level via the
 * {@code reservation_id} primary key and {@code btree_gist} exclusion constraint.
 */
public class JdbcReservationBlockRepository implements ReservationBlockRepository {

    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";
    private static final String SQLSTATE_EXCLUSION_VIOLATION = "23P01";
    private static final int MAX_RACE_RETRIES = 3;

    private static final String SQL_FIND_BY_VEHICLE =
            "SELECT reservation_id, vehicule_id, date_debut, date_fin, created_at "
                    + "FROM reservation_blocks WHERE vehicule_id = ? ORDER BY date_debut, reservation_id";
    private static final String SQL_FIND_BY_RESERVATION_ID =
            "SELECT reservation_id, vehicule_id, date_debut, date_fin, created_at "
                    + "FROM reservation_blocks WHERE reservation_id = ?";
    private static final String SQL_HAS_OVERLAP =
            "SELECT 1 FROM reservation_blocks "
                    + "WHERE vehicule_id = ? AND date_debut < ? AND date_fin > ? LIMIT 1";
    private static final String SQL_FIND_FIRST_OVERLAP =
            "SELECT reservation_id, vehicule_id, date_debut, date_fin, created_at "
                    + "FROM reservation_blocks "
                    + "WHERE vehicule_id = ? AND date_debut < ? AND date_fin > ? ORDER BY date_debut LIMIT 1";
    private static final String SQL_INSERT =
            "INSERT INTO reservation_blocks (reservation_id, vehicule_id, date_debut, date_fin, created_at) "
                    + "VALUES (?, ?, ?, ?, ?)";
    private static final String SQL_DELETE_PERIOD =
            "DELETE FROM reservation_blocks WHERE vehicule_id = ? AND date_debut = ? AND date_fin = ?";
    private static final String SQL_DELETE_PERIOD_AND_ID =
            "DELETE FROM reservation_blocks WHERE vehicule_id = ? AND date_debut = ? AND date_fin = ? "
                    + "AND reservation_id = ?";

    private final DataSource dataSource;

    public JdbcReservationBlockRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
    }

    @Override
    public List<ReservationBlock> findByVehiculeId(String vehiculeId) {
        if (vehiculeId == null) {
            return List.of();
        }
        List<ReservationBlock> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_VEHICLE)) {
            ps.setString(1, vehiculeId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(mapRow(rs));
                }
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findByVehiculeId(" + vehiculeId + ")", e);
        }
    }

    @Override
    public Optional<ReservationBlock> findByReservationId(String reservationId) {
        if (reservationId == null) {
            return Optional.empty();
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_BY_RESERVATION_ID)) {
            ps.setString(1, reservationId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findByReservationId(" + reservationId + ")", e);
        }
    }

    @Override
    public boolean hasOverlappingBlock(String vehiculeId, Instant dateDebut, Instant dateFin) {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(dateDebut, "dateDebut must not be null");
        Objects.requireNonNull(dateFin, "dateFin must not be null");

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_HAS_OVERLAP)) {
            ps.setString(1, vehiculeId);
            ps.setTimestamp(2, toMicrosTimestamp(dateFin));
            ps.setTimestamp(3, toMicrosTimestamp(dateDebut));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de hasOverlappingBlock(" + vehiculeId + ")", e);
        }
    }

    @Override
    public BlockAttemptResult createBlockAtomically(ReservationBlock candidate) {
        Objects.requireNonNull(candidate, "candidate must not be null");

        // Align sub-microsecond instants with PostgreSQL TIMESTAMPTZ microsecond storage precision.
        ReservationBlock normalized = new ReservationBlock(
                candidate.reservationId(),
                candidate.vehiculeId(),
                candidate.dateDebut().truncatedTo(ChronoUnit.MICROS),
                candidate.dateFin().truncatedTo(ChronoUnit.MICROS),
                candidate.createdAt().truncatedTo(ChronoUnit.MICROS));

        for (int attempt = 0; attempt < MAX_RACE_RETRIES; attempt++) {
            try (Connection conn = dataSource.getConnection();
                 PreparedStatement ps = conn.prepareStatement(SQL_INSERT)) {
                ps.setString(1, normalized.reservationId());
                ps.setString(2, normalized.vehiculeId());
                ps.setTimestamp(3, Timestamp.from(normalized.dateDebut()));
                ps.setTimestamp(4, Timestamp.from(normalized.dateFin()));
                ps.setTimestamp(5, Timestamp.from(normalized.createdAt()));
                ps.executeUpdate();
                return new BlockAttemptResult(
                        Outcome.CREATED,
                        normalized,
                        "Vehicule " + normalized.vehiculeId() + " bloque pour la reservation "
                                + normalized.reservationId());
            } catch (SQLException e) {
                String sqlState = e.getSQLState();
                if (!SQLSTATE_UNIQUE_VIOLATION.equals(sqlState)
                        && !SQLSTATE_EXCLUSION_VIOLATION.equals(sqlState)) {
                    throw new IllegalStateException(
                            "Erreur SQL lors de createBlockAtomically(" + normalized.reservationId() + ")", e);
                }

                // Check reservation_id first regardless of which constraint SQLSTATE fired first in Postgres.
                Optional<ReservationBlock> existingById = findByReservationId(normalized.reservationId());
                if (existingById.isPresent()) {
                    return evaluateIdempotency(normalized, existingById.get());
                }

                Optional<ReservationBlock> overlapping = findFirstOverlap(
                        normalized.vehiculeId(), normalized.dateDebut(), normalized.dateFin());
                if (overlapping.isPresent()) {
                    ReservationBlock blocker = overlapping.get();
                    return new BlockAttemptResult(
                            Outcome.OVERLAPPING_RESERVATION,
                            blocker,
                            "Chevauchement detecte pour le vehicule " + normalized.vehiculeId()
                                    + " (reservation existante : " + blocker.reservationId() + ")");
                }
                // Concurrent DELETE removed the conflicting row between INSERT failure and diagnostic query; retry.
            }
        }

        throw new IllegalStateException(
                "Impossible de resoudre le conflit concurrent pour la reservation " + normalized.reservationId());
    }

    @Override
    public int releaseBlocks(String vehiculeId, Instant dateDebut, Instant dateFin, String reservationId) {
        Objects.requireNonNull(vehiculeId, "vehiculeId must not be null");
        Objects.requireNonNull(dateDebut, "dateDebut must not be null");
        Objects.requireNonNull(dateFin, "dateFin must not be null");

        String filterReservationId = (reservationId == null || reservationId.isBlank())
                ? null
                : reservationId.trim();

        String sql = filterReservationId == null ? SQL_DELETE_PERIOD : SQL_DELETE_PERIOD_AND_ID;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, vehiculeId);
            ps.setTimestamp(2, toMicrosTimestamp(dateDebut));
            ps.setTimestamp(3, toMicrosTimestamp(dateFin));
            if (filterReservationId != null) {
                ps.setString(4, filterReservationId);
            }
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de releaseBlocks(" + vehiculeId + ")", e);
        }
    }

    private Optional<ReservationBlock> findFirstOverlap(String vehiculeId, Instant dateDebut, Instant dateFin) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SQL_FIND_FIRST_OVERLAP)) {
            ps.setString(1, vehiculeId);
            ps.setTimestamp(2, toMicrosTimestamp(dateFin));
            ps.setTimestamp(3, toMicrosTimestamp(dateDebut));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Erreur SQL lors de findFirstOverlap(" + vehiculeId + ")", e);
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

    private static Timestamp toMicrosTimestamp(Instant instant) {
        return Timestamp.from(instant.truncatedTo(ChronoUnit.MICROS));
    }

    private static ReservationBlock mapRow(ResultSet rs) throws SQLException {
        return new ReservationBlock(
                rs.getString("reservation_id"),
                rs.getString("vehicule_id"),
                rs.getTimestamp("date_debut").toInstant(),
                rs.getTimestamp("date_fin").toInstant(),
                rs.getTimestamp("created_at").toInstant());
    }
}
