package com.localdrive.reservation.repository;

import com.localdrive.reservation.entity.Reservation;
import com.localdrive.reservation.entity.StatutReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    /**
     * True when an active (non-cancelled) reservation overlaps the candidate [dateDebut, dateFin[ interval.
     * Back-to-back rentals are allowed: an existing reservation ending exactly at dateDebut is not an overlap.
     */
    @Query("""
            select count(r) > 0
            from Reservation r
            where r.vehiculeId = :vehiculeId
              and r.statut <> :statut
              and r.dateDebut < :dateFin
              and r.dateFin > :dateDebut
            """)
    boolean existsOverlap(@Param("vehiculeId") String vehiculeId,
                          @Param("statut") StatutReservation statut,
                          @Param("dateDebut") LocalDate dateDebut,
                          @Param("dateFin") LocalDate dateFin);

    List<Reservation> findByClientIdOrderByCreatedAtDescIdDesc(Long clientId);
}
