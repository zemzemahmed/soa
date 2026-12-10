package com.locadrive.flotte.exception;

/**
 * Raised when request parameters fail validation (missing fields, malformed dates, invalid GPS coordinates).
 */
public class InvalidFlotteRequestException extends RuntimeException {
    public InvalidFlotteRequestException(String message) {
        super(message);
    }

    public InvalidFlotteRequestException(String message, Throwable cause) {
        super(message, cause);
    }
}
