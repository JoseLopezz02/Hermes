package com.gateway.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class HashUtilTest {

    private static final UUID PAYMENT_ID = UUID.fromString("0199c5a0-0000-7000-8000-000000000001");

    @Test
    void joinsThePartsBeforeHashing() {
        assertThat(HashUtil.requestHash(1000L, "EUR")).isEqualTo(HashUtil.sha256("1000|EUR"));
        assertThat(HashUtil.requestHash("authorize", PAYMENT_ID)).isEqualTo(HashUtil.sha256("authorize|" + PAYMENT_ID));
    }

    @Test
    void anotherOperationOnTheSamePaymentHasAnotherHash() {
        assertThat(HashUtil.requestHash("authorize", PAYMENT_ID)).isNotEqualTo(HashUtil.requestHash("capture", PAYMENT_ID));
    }

    @Test
    void refusesAMissingPart() {
        assertThatNullPointerException().isThrownBy(() -> HashUtil.requestHash("authorize", null));
    }
}
