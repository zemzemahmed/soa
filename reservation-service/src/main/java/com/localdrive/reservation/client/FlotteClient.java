package com.localdrive.reservation.client;

import java.time.LocalDate;

/**
 * Transport-independent view of flotte-service (gRPC).
 * Both calls are unary and must be executed with a 2 second deadline.
 */
public interface FlotteClient {

    boolean verifierDisponibilite(String vehiculeId, LocalDate dateDebut, LocalDate dateFin);

    void bloquerVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin);

    void libererVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin);
}
