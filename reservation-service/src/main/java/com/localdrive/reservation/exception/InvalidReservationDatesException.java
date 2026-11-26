package com.localdrive.reservation.exception;

public class InvalidReservationDatesException extends RuntimeException {

    public InvalidReservationDatesException() {
        super("dateFin must be after dateDebut");
    }
}
