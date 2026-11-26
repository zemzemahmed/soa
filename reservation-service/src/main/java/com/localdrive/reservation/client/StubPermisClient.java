package com.localdrive.reservation.client;

import com.localdrive.reservation.config.PermisProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Locale;

/**
 * In-memory permis-service used with the "stub" profile.
 * Triggers are matched against the permit number (case-insensitive):
 * EXPIRE -> PermisExpireFault, INCONNU -> PermisInconnuFault,
 * INVALIDE -> invalid permit, DOWN -> unreachable,
 * TIMEOUT -> sleeps PERMIS_STUB_DELAY_MS (set it above the 2s timeout to demo the fallback).
 */
@Component
@Profile("stub")
public class StubPermisClient implements PermisClient {

    private final long delayMs;

    public StubPermisClient(PermisProperties properties) {
        this.delayMs = properties.stub() == null ? 0 : properties.stub().delayMs();
    }

    @Override
    public PermisResult verifierPermis(String numero, LocalDate dateNaissance) {
        String value = numero == null ? "" : numero.toUpperCase(Locale.ROOT);

        if (value.contains("DOWN")) {
            throw new PermisUnavailableException("stub: permis-service is down");
        }
        if (value.contains("TIMEOUT")) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new PermisUnavailableException("stub: permit check interrupted", e);
            }
        }
        if (value.contains("EXPIRE")) {
            throw new PermisExpireFaultException("stub: permit has expired");
        }
        if (value.contains("INCONNU")) {
            throw new PermisInconnuFaultException("stub: unknown permit");
        }
        if (value.contains("INVALIDE")) {
            return PermisResult.rejected();
        }
        return PermisResult.accepted();
    }
}
