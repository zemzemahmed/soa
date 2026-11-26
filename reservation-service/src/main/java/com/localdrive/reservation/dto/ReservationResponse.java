package com.localdrive.reservation.dto;

import com.localdrive.reservation.entity.Reservation;
import com.localdrive.reservation.entity.StatutReservation;

import java.time.Instant;
import java.time.LocalDate;

public record ReservationResponse(
        Long id,
        Long clientId,
        String vehiculeId,
        LocalDate dateDebut,
        LocalDate dateFin,
        StatutReservation statut,
        Instant createdAt
) {
    public static ReservationResponse from(Reservation reservation) {
        return new ReservationResponse(
                reservation.getId(), reservation.getClientId(), reservation.getVehiculeId(),
                reservation.getDateDebut(), reservation.getDateFin(), reservation.getStatut(),
                reservation.getCreatedAt());
    }
}
