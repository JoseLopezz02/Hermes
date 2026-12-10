package com.github.joselopezz02.gateway.exception;

import org.springframework.http.HttpStatus;

/** Client has sent too many requests in a given window (e.g. rate-limited). Maps to HTTP 429. */
public class TooManyRequestsException extends ApiException {
    public TooManyRequestsException(String message) {
        super(HttpStatus.TOO_MANY_REQUESTS, message);
    }
}
