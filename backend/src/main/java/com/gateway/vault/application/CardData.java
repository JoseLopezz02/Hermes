package com.gateway.vault.application;

import org.jspecify.annotations.NonNull;

/**
 * The card in plain form, only in serves as a class in memory
 */
public record CardData(String number, int expiryMonth, int expiryYear, String cvc) {

    /** The generated toString() would print the full number and the CVV in any log line. */
    @Override
    public @NonNull String toString() {
        String last4 = number == null || number.length() < 4 ? "****"
                        : number.substring(number.length() - 4);
        return "Card[number=****" + last4 + "]";
    }
}
