package com.gateway.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StringUtilTest {

    @Test
    void acceptsOnlyDigits() {
        assertThat(StringUtil.isNumeric("0123456789")).isTrue();
        assertThat(StringUtil.isNumeric("12a")).isFalse();
        assertThat(StringUtil.isNumeric("12 3")).isFalse();
        assertThat(StringUtil.isNumeric("-12")).isFalse();
        assertThat(StringUtil.isNumeric("١٢٣")).as("Arabic digits").isFalse();
    }

    @Test
    void refusesNoText() {
        assertThat(StringUtil.isNumeric(null)).isFalse();
        assertThat(StringUtil.isNumeric("")).isFalse();
        assertThat(StringUtil.isNumeric("  ")).isFalse();
    }
}
