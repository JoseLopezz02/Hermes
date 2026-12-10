package com.github.joselopezz02.gateway.exception;

import org.springframework.http.HttpStatus;

/** Request conflicts with the current state (e.g. concurrent edit, duplicate). Maps to HTTP 409. */
public class ConflictException extends ApiException {
    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
