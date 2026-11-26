package com.localdrive.reservation.client;

public class FlotteTimeoutException extends RuntimeException {

    public FlotteTimeoutException(String message) {
        super(message);
    }

    public FlotteTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
