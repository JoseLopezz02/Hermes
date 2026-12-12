package com.github.joselopezz02.gateway.payment.domain;

import java.util.Arrays;

public enum PaymentCurrency {
    EUR, USD, GBP, JPY, CHF;

    public static boolean validCurrency(String currency) {
        return Arrays.stream(values()).anyMatch(accepted -> accepted.name().equals(currency));
    }
}
