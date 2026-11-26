package com.localdrive.reservation.client;

public class FlotteUnavailableException extends RuntimeException {

    public FlotteUnavailableException(String message) {
        super(message);
    }

    public FlotteUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
