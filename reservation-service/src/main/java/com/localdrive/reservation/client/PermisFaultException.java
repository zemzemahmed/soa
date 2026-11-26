package com.localdrive.reservation.client;

/**
 * Base class for the SOAP faults PermisExpireFault and PermisInconnuFault.
 * Mapped to HTTP 422 by the REST advice.
 */
public class PermisFaultException extends RuntimeException {

    protected PermisFaultException(String message) {
        super(message);
    }

    protected PermisFaultException(String message, Throwable cause) {
        super(message, cause);
    }
}
