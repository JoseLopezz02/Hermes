package com.github.joselopezz02.gateway.exception;

/*
 * Exception returns a 500. Handled by the GlobalExceptionHandler on the generic exception case.
 */
public class EmailMessageValidationException extends RuntimeException {

    public EmailMessageValidationException(String message) {
        super(message);
    }
}