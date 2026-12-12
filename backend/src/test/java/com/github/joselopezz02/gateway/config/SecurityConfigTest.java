package com.github.joselopezz02.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import com.github.joselopezz02.gateway.merchant.MerchantStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.github.joselopezz02.gateway.TestcontainersConfiguration;
import com.github.joselopezz02.gateway.merchant.MerchantAuthService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class SecurityConfigTest {

	private final MockMvcTester mvc;
	private final JdbcClient jdbcClient;

	SecurityConfigTest(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbcClient) {
		this.mvc = mvc;
		this.jdbcClient = jdbcClient;
	}

	@Test
	void healthCheckIsPublic() {
		assertThat(mvc.get().uri("/actuator/health")).hasStatus(HttpStatus.OK);
	}

	@Test
	void merchantApiNeedsAuthentication() {
		assertThat(mvc.post().uri("/api/v1/payments")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void keyOfAnActiveMerchantIsAuthenticated() {
		String apiKey = newMerchant(MerchantStatus.ACTIVE.name());

		MvcTestResult result = mvc.post().uri("/api/v1/payments")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.exchange();

		// No endpoint answers this path yet: anything but 401 means the filter authenticated it.
		assertThat(result.getResponse().getStatus()).isNotEqualTo(HttpStatus.UNAUTHORIZED.value());
	}

	@Test
	void keyOfAMerchantThatIsNotActiveGets401() {
		String apiKey = newMerchant(MerchantStatus.INACTIVE.name());

		assertThat(mvc.post().uri("/api/v1/payments").header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey))
				.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void unknownKeyGets401() {
		assertThat(mvc.post().uri("/api/v1/payments").header(HttpHeaders.AUTHORIZATION, "Bearer sk_test_unknown"))
				.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void otherActuatorEndpointsAreRefused() {
		assertThat(mvc.get().uri("/actuator/env")).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void unknownPathsAreRefused() {
		assertThat(mvc.get().uri("/admin")).hasStatus(HttpStatus.FORBIDDEN);
	}

	private String newMerchant(String status) {
		String apiKey = "sk_test_" + UUID.randomUUID();
		jdbcClient.sql("""
				INSERT INTO merchant (status, name, api_key_hash)
				VALUES (:status, :name, :apiKeyHash)
				""")
				.param("status", status)
				.param("name", "Test shop")
				.param("apiKeyHash", MerchantAuthService.hashApiKey(apiKey))
				.update();
		return apiKey;
	}

}
