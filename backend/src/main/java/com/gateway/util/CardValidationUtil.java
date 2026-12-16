package com.gateway.util;

import com.gateway.config.ClockConfig;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;


public class CardValidationUtil {

    /** From 12 digits (the shortest Maestro cards) to 19 (the longest Visa cards). */
    public static boolean isValidCardNumber(String cardNumber) {
        return StringUtil.isNumeric(cardNumber) && cardNumber.length() >= 12 && cardNumber.length() <= 19;
    }

    public static boolean isValidExpiryMonth(int month) {
        return month >= 1 && month <= 12;
    }

    /**
     * A card is valid until the end of its month, in the last time zone of the world to reach it.
     * Rejecting a good card loses a sale; accepting an expired one doesn't, because the issuer
     * decides. Check the month first: a month outside 1 to 12 throws a DateTimeException.
     */
    public static boolean isValidExpiryDate(int expiryMonth, int expiryYear, Clock clock) {
        YearMonth currentMonth = YearMonth.now(clock.withZone(ZoneOffset.ofHours(ClockConfig.FINAL_TIME_ZONE)));
        YearMonth expiryDate = YearMonth.of(expiryYear, expiryMonth);

        return !expiryDate.isBefore(currentMonth);
    }

    /** 3 digits, or 4 for American Express. */
    public static boolean isValidCVC(String cvc) {
        return StringUtil.isNumeric(cvc) && cvc.length() >= 3 && cvc.length() <= 4;
    }
}
