package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.gateway.TestcontainersConfiguration;
import com.gateway.acquirer.FakeAcquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.merchant.application.MerchantAuthService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class AuthorizePaymentTest {

	private final MockMvcTester mvc;
	private final JdbcClient jdbcClient;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID paymentId;

	AuthorizePaymentTest(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbcClient, @Autowired FakeAcquirer bank) {
		this.mvc = mvc;
		this.jdbcClient = jdbcClient;
		this.bank = bank;
	}

	@BeforeEach
	void newPayment() {
		apiKey = "sk_test_" + UUID.randomUUID();
		UUID merchantId = jdbcClient.sql("""
				INSERT INTO merchant (status, name, api_key_hash)
				VALUES ('ACTIVE', 'Test shop', :apiKeyHash)
				RETURNING id
				""")
				.param("apiKeyHash", MerchantAuthService.hashApiKey(apiKey))
				.query(UUID.class)
				.single();

		paymentId = jdbcClient.sql("""
				INSERT INTO payment_order (merchant_id, amount, currency, status)
				VALUES (:merchantId, 10000, 'EUR', 'CREATED')
				RETURNING id
				""")
				.param("merchantId", merchantId)
				.query(UUID.class)
				.single();
	}

	static Stream<Arguments> bankAnswers() {
		return Stream.of(
				Arguments.of(new AcquirerAnswer.Approved("ref-1"), "AUTHORIZED", "ref-1", List.of("AUTHORIZING", "AUTHORIZED")),
				Arguments.of(new AcquirerAnswer.Declined("0190"), "FAILED", null, List.of("AUTHORIZING", "FAILED")),
				Arguments.of(new AcquirerAnswer.Rejected("SIS0218"), "FAILED", null, List.of("AUTHORIZING", "FAILED")),
				// The bank may have approved it: the payment must not look finished
				Arguments.of(new AcquirerAnswer.NoAnswer(), "AUTHORIZING", null, List.of("AUTHORIZING")));
	}

	@ParameterizedTest
	@MethodSource("bankAnswers")
	void savesWhatTheBankAnswered(AcquirerAnswer answer, String status, String reference, List<String> events) {
		bank.willAnswer(answer);

		MvcTestResult result = authorize(UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status);
		assertThat(savedPayment()).isEqualTo(new SavedPayment(status, reference));
		assertThat(eventStatuses()).containsExactlyElementsOf(events);
	}

	@Test
	void theBankGetsTheSavedAmountAndTheCardOfTheRequest() {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		authorize(UUID.randomUUID().toString());

		assertThat(bank.requests()).containsExactly(
				new AuthorizationRequest(paymentId, 10000, "EUR", "4548810000000003", 12, 2049, "012"));
	}

	@Test
	void aRetryGetsTheSameAnswerAndTheBankIsCalledOnce() {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));
		String idempotencyKey = UUID.randomUUID().toString();

		authorize(idempotencyKey);
		MvcTestResult retry = authorize(idempotencyKey);

		assertThat(retry).hasStatus(HttpStatus.OK);
		assertThat(retry).bodyJson().extractingPath("$.status").isEqualTo("AUTHORIZED");
		assertThat(bank.requests()).hasSize(1);
	}

	/** After an unknown outcome, a second request to the bank could hold the money twice. */
	@Test
	void afterNoAnswerANewKeyDoesNotCallTheBankAgain() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());

		authorize(UUID.randomUUID().toString());
		MvcTestResult second = authorize(UUID.randomUUID().toString());

		assertThat(second).hasStatus(HttpStatus.CONFLICT);
		assertThat(bank.requests()).hasSize(1);
	}

	private MvcTestResult authorize(String idempotencyKey) {
		return mvc.post().uri("/api/v1/payment/{id}/authorize", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012"}
						""")
				.exchange();
	}

	private SavedPayment savedPayment() {
		return jdbcClient.sql("SELECT status, acquirer_reference FROM payment_order WHERE id = :id")
				.param("id", paymentId)
				.query(SavedPayment.class)
				.single();
	}

	private List<String> eventStatuses() {
		return jdbcClient.sql("SELECT status FROM payment_event WHERE payment_id = :id ORDER BY id")
				.param("id", paymentId)
				.query(String.class)
				.list();
	}

	private record SavedPayment(String status, String acquirerReference) {
	}

}
