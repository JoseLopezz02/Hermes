package com.github.joselopezz02.gateway.exception;

import org.springframework.http.HttpStatus;

/** Readable request that can't be carried out (e.g. an idempotency key reused for another payment). Maps to HTTP 422. */
public class UnprocessableContentException extends ApiException {
    public UnprocessableContentException(String message) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, message);
    }
}
