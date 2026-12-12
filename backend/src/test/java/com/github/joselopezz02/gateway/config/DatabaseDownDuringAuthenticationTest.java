package com.github.joselopezz02.gateway.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.ActiveProfiles;

import com.github.joselopezz02.gateway.TestcontainersConfiguration;
import com.github.joselopezz02.gateway.merchant.MerchantAuthService;

/**
 * The database fails while the API key filter looks up the key. The merchant must get a server
 * error, not a 401 (that says the key is wrong) or a 403 (that says the key lacks permission).
 *
 * <p>A real server (RANDOM_PORT), not MockMvc: the 500 comes from the container's ERROR dispatch to
 * /error, which MockMvc never makes. See the ERROR dispatch in SecurityConfig.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class DatabaseDownDuringAuthenticationTest {

	private final int port;

	DatabaseDownDuringAuthenticationTest(@Value("${local.server.port}") int port) {
		this.port = port;
	}

	@Test
	void databaseDownDuringTheKeyLookupGets500() throws Exception {
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments"))
				.header("Authorization", "Bearer sk_test_any")
				.POST(HttpRequest.BodyPublishers.noBody())
				.build();

		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).isEqualTo(500);
		}
	}

	@TestConfiguration
	static class DatabaseDown {

		@Bean
		@Primary
		MerchantAuthService databaseDownMerchantAuthService() {
			return new MerchantAuthService(null) {
				@Override
				public Optional<UUID> findActiveMerchantId(String apiKey) {
					throw new CannotGetJdbcConnectionException("Simulated: the database is down");
				}
			};
		}
	}
}
