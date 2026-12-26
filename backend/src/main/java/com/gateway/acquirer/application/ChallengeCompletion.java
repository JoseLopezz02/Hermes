package com.gateway.acquirer.application;

import org.jspecify.annotations.NonNull;

import java.util.UUID;

/**
 * The authorization after a 3D Secure challenge: the same payment and card as the first one, plus the
 * challenge's result. The amount and currency are the saved ones, never the shop's.
 */
public record ChallengeCompletion(UUID paymentId,
                                  long amount,
                                  String currency,
                                  String cardNumber,
                                  int expiryMonth,
                                  int expiryYear,
                                  String cvc,
                                  String cres,
                                  String messageVersion) {

    /** A record prints every field by default, and a full card number must never reach a log. */
    @Override
    public @NonNull String toString() {
        String lastDigits = cardNumber.substring(Math.max(0, cardNumber.length() - 4));
        return "ChallengeCompletion[paymentId=%s, amount=%d, currency=%s, card=****%s]"
                .formatted(paymentId, amount, currency, lastDigits);
    }
}
