package com.gateway.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class CardDataValidationUtilTest {

    @Test
    void cardNumberHasFrom12To19Digits() {
        assertThat(CardValidationUtil.isValidCardNumber("4242424242424242")).isTrue();
        assertThat(CardValidationUtil.isValidCardNumber("4".repeat(12))).isTrue();
        assertThat(CardValidationUtil.isValidCardNumber("4".repeat(19))).isTrue();
        assertThat(CardValidationUtil.isValidCardNumber("4".repeat(11))).isFalse();
        assertThat(CardValidationUtil.isValidCardNumber("4".repeat(20))).isFalse();
        assertThat(CardValidationUtil.isValidCardNumber("4242 4242 4242 4242")).isFalse();
        assertThat(CardValidationUtil.isValidCardNumber(null)).isFalse();
    }

    @Test
    void cvcHas3Or4Digits() {
        assertThat(CardValidationUtil.isValidCVC("012")).isTrue();
        assertThat(CardValidationUtil.isValidCVC("1234")).isTrue();
        assertThat(CardValidationUtil.isValidCVC("12")).isFalse();
        assertThat(CardValidationUtil.isValidCVC("12345")).isFalse();
        assertThat(CardValidationUtil.isValidCVC(null)).isFalse();
    }

    @Test
    void monthGoesFrom1To12() {
        assertThat(CardValidationUtil.isValidExpiryMonth(1)).isTrue();
        assertThat(CardValidationUtil.isValidExpiryMonth(12)).isTrue();
        assertThat(CardValidationUtil.isValidExpiryMonth(0)).isFalse();
        assertThat(CardValidationUtil.isValidExpiryMonth(13)).isFalse();
    }

    @Test
    void cardIsValidDuringItsWholeMonth() {
        Clock middleOfDecember = clockAt("2026-12-15T10:00:00Z");

        assertThat(CardValidationUtil.isValidExpiryDate(12, 2026, middleOfDecember)).isTrue();
        assertThat(CardValidationUtil.isValidExpiryDate(1, 2027, middleOfDecember)).isTrue();
        assertThat(CardValidationUtil.isValidExpiryDate(11, 2026, middleOfDecember)).isFalse();
    }

    @Test
    void cardExpiresWhenItsMonthHasEndedEverywhere() {
        assertThat(CardValidationUtil.isValidExpiryDate(12, 2026, clockAt("2027-01-01T11:59:59Z"))).isTrue();
        assertThat(CardValidationUtil.isValidExpiryDate(12, 2026, clockAt("2027-01-01T12:00:00Z"))).isFalse();
    }

    private static Clock clockAt(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }
}
