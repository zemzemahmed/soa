package com.localdrive.permis.exception;

/**
 * Thrown when the permit has expired (dateExpiration before today).
 */
public class PermisExpireException extends RuntimeException {

    private final String numeroPermis;

    public PermisExpireException(String numeroPermis, String message) {
        super(message);
        this.numeroPermis = numeroPermis;
    }

    public String getNumeroPermis() {
        return numeroPermis;
    }
}
