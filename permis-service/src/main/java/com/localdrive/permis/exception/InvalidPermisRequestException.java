package com.localdrive.permis.exception;

public class InvalidPermisRequestException extends RuntimeException {
    public InvalidPermisRequestException(String message) {
        super(message);
    }
}