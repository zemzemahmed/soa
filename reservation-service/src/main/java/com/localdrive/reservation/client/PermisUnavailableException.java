package com.localdrive.reservation.client;

/**
 * Transport-level failure of permis-service. Retryable: leads to the
 * EN_ATTENTE_VERIFICATION fallback when retries/circuit breaker give up.
 */
public class PermisUnavailableException extends RuntimeException {

    public PermisUnavailableException(String message) {
        super(message);
    }

    public PermisUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
