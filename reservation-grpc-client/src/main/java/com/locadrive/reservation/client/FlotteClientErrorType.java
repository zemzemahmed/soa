package com.locadrive.reservation.client;

import io.grpc.Status;

/**
 * Typed client-side error categories mapped from standard gRPC status codes.
 */
public enum FlotteClientErrorType {
    VEHICLE_NOT_FOUND,
    INVALID_REQUEST,
    VEHICLE_UNAVAILABLE_FOR_BLOCK,
    DEADLINE_EXCEEDED,
    SERVICE_UNAVAILABLE,
    INTERNAL_ERROR,
    UNKNOWN;

    public static FlotteClientErrorType fromGrpcCode(Status.Code code) {
        if (code == null) {
            return UNKNOWN;
        }
        return switch (code) {
            case NOT_FOUND -> VEHICLE_NOT_FOUND;
            case INVALID_ARGUMENT -> INVALID_REQUEST;
            case FAILED_PRECONDITION -> VEHICLE_UNAVAILABLE_FOR_BLOCK;
            case DEADLINE_EXCEEDED -> DEADLINE_EXCEEDED;
            case UNAVAILABLE -> SERVICE_UNAVAILABLE;
            case INTERNAL -> INTERNAL_ERROR;
            default -> UNKNOWN;
        };
    }
}
