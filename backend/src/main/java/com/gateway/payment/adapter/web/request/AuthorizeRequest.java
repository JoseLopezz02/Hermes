package com.gateway.payment.adapter.web.request;


import org.jspecify.annotations.NonNull;

public record AuthorizeRequest(String cardNumber, int expiryMonth, int expiryYear, String cvc) {

    @Override
    public @NonNull String toString() {
        return "AuthorizeRequest[card=****]";
    }
}