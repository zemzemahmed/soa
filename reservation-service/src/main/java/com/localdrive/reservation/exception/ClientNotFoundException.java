package com.localdrive.reservation.exception;

public class ClientNotFoundException extends RuntimeException {

    public ClientNotFoundException(Long id) {
        super("Client not found: " + id);
    }
}
