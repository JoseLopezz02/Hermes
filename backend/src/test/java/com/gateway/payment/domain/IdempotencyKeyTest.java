package com.gateway.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.gateway.payment.domain.IdempotencyKey;
import org.junit.jupiter.api.Test;

/** Plain unit test: no Spring context, no database. */
class IdempotencyKeyTest {

	@Test
	void acceptsAnyTextOfUpTo255Characters() {
		assertThat(IdempotencyKey.validKey("8e03978e-40d5-43e8-bc93-6894a57f9324")).isTrue();
		assertThat(IdempotencyKey.validKey("k")).isTrue();
		assertThat(IdempotencyKey.validKey("k".repeat(255))).isTrue();
	}

	@Test
	void refusesNoTextAndLongerText() {
		assertThat(IdempotencyKey.validKey("k".repeat(256))).isFalse();
		assertThat(IdempotencyKey.validKey("")).isFalse();
		assertThat(IdempotencyKey.validKey("   ")).isFalse();
		assertThat(IdempotencyKey.validKey(null)).isFalse();
	}

}
