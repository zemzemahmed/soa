package com.localdrive.reservation.dto;

import com.localdrive.reservation.entity.StatutReservation;
import jakarta.validation.constraints.NotNull;

public record CancelRequest(@NotNull StatutReservation statut) {
}
