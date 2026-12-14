package com.gateway.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.gateway.payment.domain.PaymentCurrency;
import org.junit.jupiter.api.Test;

/** Plain unit test: no Spring context, no database. */
class PaymentCurrencyTest {

	@Test
	void acceptsTheCurrenciesInTheList() {
		assertThat(PaymentCurrency.validCurrency("EUR")).isTrue();
		assertThat(PaymentCurrency.validCurrency("JPY")).isTrue();
	}

	@Test
	void refusesEverythingElse() {
		assertThat(PaymentCurrency.validCurrency("ZZZ")).isFalse();
		assertThat(PaymentCurrency.validCurrency("EURO")).isFalse();
		assertThat(PaymentCurrency.validCurrency("eur")).isFalse();
		assertThat(PaymentCurrency.validCurrency("")).isFalse();
		assertThat(PaymentCurrency.validCurrency(null)).isFalse();
	}

}
