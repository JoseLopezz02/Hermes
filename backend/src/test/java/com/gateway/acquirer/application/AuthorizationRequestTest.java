package com.gateway.acquirer.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class AuthorizationRequestTest {

	private static final String CARD = "4548810000000003";

	@Test
	void neverPrintsTheFullCardNumberOrTheCvc() {
		assertThat(new AuthorizationRequest(UUID.randomUUID(), 10000, "EUR", CARD, 12, 2049, "987").toString())
				.contains("****0003")
				.doesNotContain(CARD)
				.doesNotContain("cvc");
	}

}
