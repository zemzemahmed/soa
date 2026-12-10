package com.localdrive.reservation.client;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Locale;

/**
 * In-memory flotte-service used with the "stub" profile.
 * Triggers are matched against vehiculeId (case-insensitive):
 * NOT_FOUND -> 404, UNAVAILABLE -> 409, TIMEOUT -> 504, DOWN -> 503.
 */
@Component
@Profile("stub")
public class StubFlotteClient implements FlotteClient {

    @Override
    public boolean verifierDisponibilite(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        String value = vehiculeId == null ? "" : vehiculeId.toUpperCase(Locale.ROOT);
        if (value.contains("NOT_FOUND")) {
            throw new VehiculeNotFoundException("stub: vehicle not found: " + vehiculeId);
        }
        if (value.contains("UNAVAILABLE")) {
            throw new VehiculeIndisponibleException("stub: vehicle already rented: " + vehiculeId);
        }
        if (value.contains("TIMEOUT")) {
            throw new FlotteTimeoutException("stub: flotte-service deadline exceeded");
        }
        if (value.contains("DOWN")) {
            throw new FlotteUnavailableException("stub: flotte-service unavailable");
        }
        return true;
    }

    @Override
    public void bloquerVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        // The stub does not need to keep state: the reservations table is the source of truth.
    }

    @Override
    public void libererVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        // No-op for stub profile.
    }
}
