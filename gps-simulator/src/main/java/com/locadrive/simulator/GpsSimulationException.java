package com.locadrive.simulator;

import io.grpc.Status;

/**
 * Raised when GPS telemetry streaming fails or is rejected by {@code flotte-service}.
 */
public class GpsSimulationException extends RuntimeException {

    private final Status.Code statusCode;

    public GpsSimulationException(String message, Status.Code statusCode, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
    }

    public GpsSimulationException(String message, Throwable cause) {
        this(message, Status.Code.UNKNOWN, cause);
    }

    public Status.Code getStatusCode() {
        return statusCode;
    }
}
