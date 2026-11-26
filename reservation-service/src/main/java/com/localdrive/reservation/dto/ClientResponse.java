package com.localdrive.reservation.dto;

import com.localdrive.reservation.entity.Client;

import java.time.LocalDate;

public record ClientResponse(
        Long id,
        String nom,
        String prenom,
        String email,
        String numeroPermis,
        LocalDate dateNaissance
) {
    public static ClientResponse from(Client client) {
        return new ClientResponse(
                client.getId(), client.getNom(), client.getPrenom(), client.getEmail(),
                client.getNumeroPermis(), client.getDateNaissance());
    }
}
