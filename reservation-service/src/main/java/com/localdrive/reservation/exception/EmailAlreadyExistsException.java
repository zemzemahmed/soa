package com.localdrive.reservation.exception;

public class EmailAlreadyExistsException extends RuntimeException {

    public EmailAlreadyExistsException(String email) {
        super("A client already exists with email: " + email);
    }
}
