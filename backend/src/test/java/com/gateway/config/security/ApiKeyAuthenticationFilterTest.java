package com.gateway.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.gateway.config.security.ApiKeyAuthenticationFilter;
import com.gateway.config.security.AuthenticatedMerchant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import com.gateway.merchant.application.MerchantAuthService;
import com.gateway.merchant.adapter.db.MerchantRepository;

/** Plain unit test: no Spring context, no database. The SQL is covered by SecurityConfigTest. */
class ApiKeyAuthenticationFilterTest {

	private static final String KNOWN_KEY = "sk_test_known";
	private static final UUID MERCHANT_ID = UUID.fromString("0193b3a0-0000-7000-8000-000000000001");

	private final List<String> lookedUpHashes = new ArrayList<>();

	/** Answers like a merchant table with one active merchant, whose key is KNOWN_KEY. */
	private final MerchantRepository repository = new MerchantRepository(null) {
		@Override
		public Optional<UUID> findActiveIdByApiKeyHash(String apiKeyHash) {
			lookedUpHashes.add(apiKeyHash);
			return apiKeyHash.equals(MerchantAuthService.hashApiKey(KNOWN_KEY))
					? Optional.of(MERCHANT_ID)
					: Optional.empty();
		}
	};

	private final ApiKeyAuthenticationFilter filter =
			new ApiKeyAuthenticationFilter(new MerchantAuthService(repository));

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void knownKeyAuthenticatesWithTheMerchantIdOnly() throws Exception {
		Authentication authentication = authenticationSeenByTheChain("Bearer " + KNOWN_KEY);

		assertThat(authentication).isNotNull();
		assertThat(authentication.isAuthenticated()).isTrue();
		assertThat(authentication.getPrincipal()).isEqualTo(new AuthenticatedMerchant(MERCHANT_ID));
		assertThat(authentication.getCredentials()).isNull();
		assertThat(authentication.getAuthorities()).isEmpty();
	}

	@Test
	void unknownKeySetsNothing() throws Exception {
		assertThat(authenticationSeenByTheChain("Bearer sk_test_unknown")).isNull();
	}

	@Test
	void missingHeaderOtherSchemeOrEmptyKeySetNothingAndSkipTheLookup() throws Exception {
		assertThat(authenticationSeenByTheChain(null)).isNull();
		assertThat(authenticationSeenByTheChain("Basic " + KNOWN_KEY)).isNull();
		assertThat(authenticationSeenByTheChain("Bearer ")).isNull();
		assertThat(authenticationSeenByTheChain("Bearer" + KNOWN_KEY)).isNull();

		assertThat(lookedUpHashes).isEmpty();
	}

	@Test
	void schemeNameIgnoresCase() throws Exception {
		// RFC 9110, section 11.1: the authentication scheme is a case-insensitive token.
		assertThat(authenticationSeenByTheChain("bearer " + KNOWN_KEY)).isNotNull();
	}

	@Test
	void keyIsHashedWithSha256AsLowercaseHex() {
		// The standard SHA-256 test vector for "abc" (also what `printf %s abc | shasum -a 256` prints).
		assertThat(MerchantAuthService.hashApiKey("abc"))
				.isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
	}

	/** Runs the filter and returns the Authentication that the next filter in the chain sees. */
	private Authentication authenticationSeenByTheChain(String authorizationHeader) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/payments");
		if (authorizationHeader != null) {
			request.addHeader("Authorization", authorizationHeader);
		}
		AtomicReference<Authentication> seen = new AtomicReference<>();

		filter.doFilter(request, new MockHttpServletResponse(),
				(req, res) -> seen.set(SecurityContextHolder.getContext().getAuthentication()));

		SecurityContextHolder.clearContext();
		return seen.get();
	}
}
