package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.merchant.application.MerchantAuthService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class CapturePaymentTest {

	private final MockMvcTester mvc;
	private final JdbcClient jdbcClient;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID merchantId;
	private UUID paymentId;

	CapturePaymentTest(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbcClient, @Autowired FakeAcquirer bank) {
		this.mvc = mvc;
		this.jdbcClient = jdbcClient;
		this.bank = bank;
	}

	@BeforeEach
	void authorizedPayment() {
		bank.willAnswer(new AcquirerAnswer.Approved("order-1"));
		apiKey = "sk_test_" + UUID.randomUUID();
		merchantId = newMerchant(apiKey);
		paymentId = newPayment(merchantId, "AUTHORIZED", "order-1");
	}

	@Test
	void theBankGetsTheReferenceAndTheSavedAmount() {
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = capture(paymentId, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(bank.captures()).containsExactly(new CaptureRequest(paymentId, "order-1", 10000, "EUR"));
		assertThat(eventStatuses(paymentId)).as("saved before the bank was called").startsWith("CAPTURING");
		assertThat(paymentOfKey(idempotencyKey)).isEqualTo(paymentId);
	}

	@Test
	void anApprovedCaptureEndsCapturedAndKeepsTheAuthorizationsReference() {
		bank.willAnswer(new AcquirerAnswer.Approved("another-reference"));

		MvcTestResult result = capture(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CAPTURED");
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(referenceOf(paymentId)).as("void and refund send this one to the bank").isEqualTo("order-1");
		assertThat(eventStatuses(paymentId)).containsExactly("CAPTURING", "CAPTURED");
	}

	@ParameterizedTest
	@MethodSource("refusals")
	void aRefusedCaptureEndsFailedAndKeepsTheReference(AcquirerAnswer refusal) {
		bank.willAnswer(refusal);

		MvcTestResult result = capture(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("FAILED");
		assertThat(statusOf(paymentId)).isEqualTo("FAILED");
		assertThat(referenceOf(paymentId)).as("a refusal doesn't erase it").isEqualTo("order-1");
		assertThat(eventStatuses(paymentId)).containsExactly("CAPTURING", "FAILED");
	}

	static Stream<AcquirerAnswer> refusals() {
		return Stream.of(new AcquirerAnswer.Declined("0190"), new AcquirerAnswer.Rejected("SIS0218"));
	}

	/** The bank may have taken the money: the payment must not look finished, either way. */
	@Test
	void aCaptureWithNoAnswerStaysCapturing() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());

		MvcTestResult result = capture(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CAPTURING");
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURING");
		assertThat(eventStatuses(paymentId)).containsExactly("CAPTURING");
	}

	@Test
	void aRetryAfterTheCaptureGetsItsResultAndTheBankIsCalledOnce() {
		String idempotencyKey = UUID.randomUUID().toString();

		capture(paymentId, idempotencyKey);
		MvcTestResult retry = capture(paymentId, idempotencyKey);

		assertThat(retry).hasStatus(HttpStatus.OK);
		assertThat(retry).bodyJson().extractingPath("$.status").isEqualTo("CAPTURED");
		assertThat(bank.captures()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "CREATED", "AUTHORIZING", "CAPTURING", "CAPTURED", "FAILED" })
	void onlyAnAuthorizedPaymentCanBeCaptured(String status) {
		UUID payment = newPayment(merchantId, status, null);
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = capture(payment, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(statusOf(payment)).isEqualTo(status);
		assertThat(bank.captures()).isEmpty();
		assertThat(keyIsSaved(idempotencyKey)).as("a refused request doesn't use up its key").isFalse();
	}

	@Test
	void aPaymentThatDoesNotExistGets404() {
		MvcTestResult result = capture(UUID.randomUUID(), UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(bank.captures()).isEmpty();
	}

	@Test
	void anotherShopsPaymentGets404AndDoesNotMove() {
		UUID otherShop = newMerchant("sk_test_" + UUID.randomUUID());
		UUID otherPayment = newPayment(otherShop, "AUTHORIZED", "order-2");

		MvcTestResult result = capture(otherPayment, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(statusOf(otherPayment)).isEqualTo("AUTHORIZED");
		assertThat(bank.captures()).isEmpty();
	}

	/** After an unknown outcome the money may have been taken: asking the bank again could take it twice. */
	@Test
	void aRetryWhileCapturingGets409AndTheBankIsCalledOnce() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());
		String idempotencyKey = UUID.randomUUID().toString();

		capture(paymentId, idempotencyKey);
		MvcTestResult retry = capture(paymentId, idempotencyKey);

		assertThat(retry).hasStatus(HttpStatus.CONFLICT);
		assertThat(bank.captures()).hasSize(1);
	}

	@Test
	void aSecondCaptureWithANewKeyGets409() {
		capture(paymentId, UUID.randomUUID().toString());
		MvcTestResult second = capture(paymentId, UUID.randomUUID().toString());

		assertThat(second).hasStatus(HttpStatus.CONFLICT);
		assertThat(bank.captures()).hasSize(1);
	}

	@Test
	void aKeyUsedForAnotherPaymentGets422() {
		UUID secondPayment = newPayment(merchantId, "AUTHORIZED", "order-2");
		String idempotencyKey = UUID.randomUUID().toString();

		capture(paymentId, idempotencyKey);
		MvcTestResult reused = capture(secondPayment, idempotencyKey);

		assertThat(reused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(statusOf(secondPayment)).isEqualTo("AUTHORIZED");
		assertThat(bank.captures()).hasSize(1);
	}

	/** With the same hash as the authorization, the capture would look like its retry and get a 200. */
	@Test
	void theKeyThatAuthorizedThePaymentCannotCaptureIt() {
		UUID created = newPayment(merchantId, "CREATED", null);
		String idempotencyKey = UUID.randomUUID().toString();
		authorize(created, idempotencyKey);

		MvcTestResult result = capture(created, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(statusOf(created)).isEqualTo("AUTHORIZED");
		assertThat(bank.captures()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 256 })
	void aKeyThatIsEmptyOrTooLongGets400(int length) {
		MvcTestResult result = capture(paymentId, "k".repeat(length));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(bank.captures()).isEmpty();
	}

	@Test
	void aRequestWithoutKeyGets400() {
		MvcTestResult result = mvc.post().uri("/api/v1/payment/{id}/capture", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.exchange();

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(bank.captures()).isEmpty();
	}

	private MvcTestResult capture(UUID payment, String idempotencyKey) {
		return mvc.post().uri("/api/v1/payment/{id}/capture", payment)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.exchange();
	}

	private void authorize(UUID payment, String idempotencyKey) {
		assertThat(mvc.post().uri("/api/v1/payment/{id}/authorize", payment)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012"}
						""")
				.exchange()).hasStatus(HttpStatus.OK);
	}

	private UUID newMerchant(String key) {
		return jdbcClient.sql("""
				INSERT INTO merchant (status, name, api_key_hash)
				VALUES ('ACTIVE', 'Test shop', :apiKeyHash)
				RETURNING id
				""")
				.param("apiKeyHash", MerchantAuthService.hashApiKey(key))
				.query(UUID.class)
				.single();
	}

	private UUID newPayment(UUID merchant, String status, String acquirerReference) {
		return jdbcClient.sql("""
				INSERT INTO payment_order (merchant_id, amount, currency, status, acquirer_reference)
				VALUES (:merchantId, 10000, 'EUR', :status, :acquirerReference)
				RETURNING id
				""")
				.param("merchantId", merchant)
				.param("status", status)
				.param("acquirerReference", acquirerReference)
				.query(UUID.class)
				.single();
	}

	private String statusOf(UUID payment) {
		return jdbcClient.sql("SELECT status FROM payment_order WHERE id = :id")
				.param("id", payment)
				.query(String.class)
				.single();
	}

	private String referenceOf(UUID payment) {
		return jdbcClient.sql("SELECT acquirer_reference FROM payment_order WHERE id = :id")
				.param("id", payment)
				.query(String.class)
				.single();
	}

	private List<String> eventStatuses(UUID payment) {
		return jdbcClient.sql("SELECT status FROM payment_event WHERE payment_id = :id ORDER BY id")
				.param("id", payment)
				.query(String.class)
				.list();
	}

	private boolean keyIsSaved(String idempotencyKey) {
		return jdbcClient.sql("SELECT count(*) FROM idempotency_key WHERE merchant_id = :merchantId AND key = :key")
				.param("merchantId", merchantId)
				.param("key", idempotencyKey)
				.query(Long.class)
				.single() > 0;
	}

	private UUID paymentOfKey(String idempotencyKey) {
		return jdbcClient.sql("SELECT payment_id FROM idempotency_key WHERE merchant_id = :merchantId AND key = :key")
				.param("merchantId", merchantId)
				.param("key", idempotencyKey)
				.query(UUID.class)
				.single();
	}

}
