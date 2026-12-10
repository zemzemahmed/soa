package com.locadrive.flotte.grpc;

import com.locadrive.flotte.exception.InvalidFlotteRequestException;
import com.locadrive.flotte.exception.VehicleNotFoundException;
import com.locadrive.flotte.exception.VehicleUnavailableException;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Translates domain exceptions into standard gRPC {@link StatusRuntimeException} responses.
 */
public final class FlotteExceptionMapper {

    private static final Logger log = LoggerFactory.getLogger(FlotteExceptionMapper.class);

    private FlotteExceptionMapper() {
    }

    public static StatusRuntimeException toStatusRuntimeException(Throwable throwable) {
        if (throwable instanceof StatusRuntimeException sre) {
            return sre;
        }
        if (throwable instanceof VehicleNotFoundException ex) {
            log.warn("Requete rejetee (NOT_FOUND) : {}", ex.getMessage());
            return Status.NOT_FOUND.withDescription(ex.getMessage()).asRuntimeException();
        }
        if (throwable instanceof InvalidFlotteRequestException ex) {
            log.warn("Requete invalide (INVALID_ARGUMENT) : {}", ex.getMessage());
            return Status.INVALID_ARGUMENT.withDescription(ex.getMessage()).asRuntimeException();
        }
        if (throwable instanceof VehicleUnavailableException ex) {
            log.warn("Precondition non satisfaite (FAILED_PRECONDITION) : {}", ex.getMessage());
            return Status.FAILED_PRECONDITION.withDescription(ex.getMessage()).asRuntimeException();
        }
        log.error("Erreur interne inattendue dans flotte-service", throwable);
        return Status.INTERNAL
                .withDescription("Erreur interne inattendue du service flotte")
                .asRuntimeException();
    }
}
