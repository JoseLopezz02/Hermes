package com.gateway.acquirer.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class AuthorizationRequestTest {

	private static final String CARD = "4548810000000003";

	@Test
	void neverPrintsTheFullCardNumberOrTheCvc() {
		assertThat(new AuthorizationRequest(UUID.randomUUID(), 10000, "EUR", CARD, 12, 2049, "987",
				new AuthorizationRequest.Browser("text/html", "Mozilla/5.0", "es-ES", false, true, 24, 900, 1440, -60),
				"http://localhost:8080/api/3ds/notification/a-token").toString())
				.doesNotContain("a-token")
				.contains("****0003")
				.doesNotContain(CARD)
				.doesNotContain("cvc");
	}

}
