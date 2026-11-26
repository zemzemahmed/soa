package com.localdrive.reservation.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record ReservationCreateRequest(
        @NotNull Long clientId,
        @NotBlank @Size(max = 64) String vehiculeId,
        @NotNull LocalDate dateDebut,
        @NotNull LocalDate dateFin
) {
    @AssertTrue(message = "dateFin must be after dateDebut")
    public boolean isDateFinValide() {
        return dateDebut == null || dateFin == null || dateFin.isAfter(dateDebut);
    }
}
