package com.localdrive.permis.exception;

/**
 * Thrown when the permit number is not found in the database
 * or when the date of birth does not match.
 */
public class PermisInconnuException extends RuntimeException {

    private final String numeroPermis;

    public PermisInconnuException(String numeroPermis, String message) {
        super(message);
        this.numeroPermis = numeroPermis;
    }

    public String getNumeroPermis() {
        return numeroPermis;
    }
}
