package com.gateway.acquirer.application;


import org.jspecify.annotations.NonNull;

import java.util.UUID;


public record AuthorizationRequest(UUID paymentId,
                                   long amount,
                                   String currency,
                                   String cardNumber,
                                   int expiryMonth,
                                   int expiryYear,
                                   String cvc) {

    /** A record prints every field by default, and a full card number must never reach a log. */
    @Override
    public @NonNull String toString() {
        String lastDigits = cardNumber.substring(Math.max(0, cardNumber.length() - 4));
        return "AuthorizationRequest[paymentId=%s, amount=%d, currency=%s, card=****%s]"
                .formatted(paymentId, amount, currency, lastDigits);
    }
}
