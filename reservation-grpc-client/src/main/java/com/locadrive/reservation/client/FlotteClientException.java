package com.locadrive.reservation.client;

import io.grpc.Status;

/**
 * Exception thrown by {@link ReservationFlotteGrpcClient} translating gRPC status codes
 * into structured client-side errors for {@code reservation-service}.
 */
public class FlotteClientException extends RuntimeException {

    private final FlotteClientErrorType errorType;
    private final Status.Code grpcStatusCode;

    public FlotteClientException(
            FlotteClientErrorType errorType,
            Status.Code grpcStatusCode,
            String message,
            Throwable cause) {
        super(message, cause);
        this.errorType = errorType;
        this.grpcStatusCode = grpcStatusCode;
    }

    public FlotteClientException(
            FlotteClientErrorType errorType,
            Status.Code grpcStatusCode,
            String message) {
        this(errorType, grpcStatusCode, message, null);
    }

    public FlotteClientErrorType getErrorType() {
        return errorType;
    }

    public Status.Code getGrpcStatusCode() {
        return grpcStatusCode;
    }
}
