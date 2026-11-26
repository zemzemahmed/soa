package com.localdrive.reservation.client;

import java.time.LocalDate;

/**
 * Transport-independent view of permis-service (SOAP).
 */
public interface PermisClient {

    PermisResult verifierPermis(String numero, LocalDate dateNaissance);
}
