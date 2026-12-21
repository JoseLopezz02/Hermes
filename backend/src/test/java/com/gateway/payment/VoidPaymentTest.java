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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.gateway.TestcontainersConfiguration;
import com.gateway.acquirer.FakeAcquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.merchant.application.MerchantAuthService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class VoidPaymentTest {

	private final MockMvcTester mvc;
	private final JdbcClient jdbcClient;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID merchantId;
	private UUID paymentId;

	VoidPaymentTest(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbcClient, @Autowired FakeAcquirer bank) {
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

		MvcTestResult result = voidPayment(paymentId, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(bank.cancels()).containsExactly(new CancelRequest(paymentId, "order-1", 10000, "EUR"));
		assertThat(eventStatuses(paymentId)).as("saved before the bank was called").startsWith("VOIDING");
		assertThat(paymentOfKey(idempotencyKey)).isEqualTo(paymentId);
	}

	@Test
	void anApprovedVoidEndsVoidedAndKeepsTheReference() {
		bank.willAnswer(new AcquirerAnswer.Approved("another-reference"));

		MvcTestResult result = voidPayment(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("VOIDED");
		assertThat(statusOf(paymentId)).isEqualTo("VOIDED");
		assertThat(referenceOf(paymentId)).isEqualTo("order-1");
		assertThat(eventStatuses(paymentId)).containsExactly("VOIDING", "VOIDED");
	}

	/** The bank didn't cancel, so the hold is still there: the shop can capture it or try the void again. */
	@ParameterizedTest
	@MethodSource("refusals")
	void aRefusedVoidGoesBackToAuthorized(AcquirerAnswer refusal) {
		bank.willAnswer(refusal);

		MvcTestResult result = voidPayment(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("AUTHORIZED");
		assertThat(statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(referenceOf(paymentId)).as("a refusal doesn't erase it").isEqualTo("order-1");
		assertThat(eventStatuses(paymentId)).containsExactly("VOIDING", "AUTHORIZED");
	}

	static Stream<AcquirerAnswer> refusals() {
		return Stream.of(new AcquirerAnswer.Declined("0190"), new AcquirerAnswer.Rejected("SIS0218"));
	}

	/** The hold may already be gone: the payment must not look authorized, nor voided. */
	@Test
	void aVoidWithNoAnswerStaysVoiding() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());

		MvcTestResult result = voidPayment(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("VOIDING");
		assertThat(statusOf(paymentId)).isEqualTo("VOIDING");
		assertThat(eventStatuses(paymentId)).containsExactly("VOIDING");
	}

	@Test
	void aRetryAfterTheVoidGetsItsResultAndTheBankIsCalledOnce() {
		String idempotencyKey = UUID.randomUUID().toString();

		voidPayment(paymentId, idempotencyKey);
		MvcTestResult retry = voidPayment(paymentId, idempotencyKey);

		assertThat(retry).hasStatus(HttpStatus.OK);
		assertThat(retry).bodyJson().extractingPath("$.status").isEqualTo("VOIDED");
		assertThat(bank.cancels()).hasSize(1);
	}

	@Test
	void aRetryWhileVoidingGets409AndTheBankIsCalledOnce() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());
		String idempotencyKey = UUID.randomUUID().toString();

		voidPayment(paymentId, idempotencyKey);
		MvcTestResult retry = voidPayment(paymentId, idempotencyKey);

		assertThat(retry).hasStatus(HttpStatus.CONFLICT);
		assertThat(retry).bodyJson().extractingPath("$.message")
				.isEqualTo("This payment is still being voided. Please wait a moment and try again.");
		assertThat(bank.cancels()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "CREATED", "AUTHORIZING", "CAPTURING", "CAPTURED", "VOIDING", "VOIDED", "FAILED" })
	void onlyAnAuthorizedPaymentCanBeVoided(String status) {
		UUID payment = newPayment(merchantId, status, null);
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = voidPayment(payment, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(statusOf(payment)).isEqualTo(status);
		assertThat(bank.cancels()).isEmpty();
		assertThat(keyIsSaved(idempotencyKey)).as("a refused request doesn't use up its key").isFalse();
	}

	@Test
	void aSecondVoidWithANewKeyGets409() {
		voidPayment(paymentId, UUID.randomUUID().toString());
		MvcTestResult second = voidPayment(paymentId, UUID.randomUUID().toString());

		assertThat(second).hasStatus(HttpStatus.CONFLICT);
		assertThat(bank.cancels()).hasSize(1);
	}

	@Test
	void aVoidedPaymentCannotBeCaptured() {
		voidPayment(paymentId, UUID.randomUUID().toString());

		MvcTestResult capture = mvc.post().uri("/api/v1/payment/{id}/capture", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.exchange();

		assertThat(capture).hasStatus(HttpStatus.CONFLICT);
		assertThat(bank.captures()).isEmpty();
	}

	/** With the same hash as the capture, the void would look like its retry and get a 200. */
	@Test
	void theKeyThatCapturedThePaymentCannotVoidIt() {
		String idempotencyKey = UUID.randomUUID().toString();
		assertThat(mvc.post().uri("/api/v1/payment/{id}/capture", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.exchange()).hasStatus(HttpStatus.OK);

		MvcTestResult result = voidPayment(paymentId, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(bank.cancels()).isEmpty();
	}

	@Test
	void aKeyUsedForAnotherPaymentGets422() {
		UUID secondPayment = newPayment(merchantId, "AUTHORIZED", "order-2");
		String idempotencyKey = UUID.randomUUID().toString();

		voidPayment(paymentId, idempotencyKey);
		MvcTestResult reused = voidPayment(secondPayment, idempotencyKey);

		assertThat(reused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(statusOf(secondPayment)).isEqualTo("AUTHORIZED");
		assertThat(bank.cancels()).hasSize(1);
	}

	@Test
	void aPaymentThatDoesNotExistGets404() {
		MvcTestResult result = voidPayment(UUID.randomUUID(), UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(bank.cancels()).isEmpty();
	}

	@Test
	void anotherShopsPaymentGets404AndDoesNotMove() {
		UUID otherShop = newMerchant("sk_test_" + UUID.randomUUID());
		UUID otherPayment = newPayment(otherShop, "AUTHORIZED", "order-2");

		MvcTestResult result = voidPayment(otherPayment, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(statusOf(otherPayment)).isEqualTo("AUTHORIZED");
		assertThat(bank.cancels()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 256 })
	void aKeyThatIsEmptyOrTooLongGets400(int length) {
		MvcTestResult result = voidPayment(paymentId, "k".repeat(length));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(bank.cancels()).isEmpty();
	}

	@Test
	void aRequestWithoutKeyGets400() {
		MvcTestResult result = mvc.post().uri("/api/v1/payment/{id}/void", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.exchange();

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(bank.cancels()).isEmpty();
	}

	private MvcTestResult voidPayment(UUID payment, String idempotencyKey) {
		return mvc.post().uri("/api/v1/payment/{id}/void", payment)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.exchange();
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
