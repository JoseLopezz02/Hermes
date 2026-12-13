package com.github.joselopezz02.gateway.payment.domain;

import java.util.UUID;

/** What a shop used a key for: the request it sent, and the payment that request created. */
public record IdempotencyKey(String requestHash, UUID paymentId) {

    public static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private static final int MAX_LENGTH = 255; // the size of the column

    public static boolean validKey(String key) {
        return key != null && !key.isBlank() && key.length() <= MAX_LENGTH;
    }
}
