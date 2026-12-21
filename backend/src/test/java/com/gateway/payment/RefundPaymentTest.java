package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import com.gateway.acquirer.application.RefundRequest;
import com.gateway.merchant.application.MerchantAuthService;


@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class RefundPaymentTest {

	private static final String FULL_AMOUNT = """
			{"amount": 10000}
			""";

	private final MockMvcTester mvc;
	private final JdbcClient jdbcClient;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID merchantId;
	private UUID paymentId;

	RefundPaymentTest(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbcClient, @Autowired FakeAcquirer bank) {
		this.mvc = mvc;
		this.jdbcClient = jdbcClient;
		this.bank = bank;
	}

	@BeforeEach
	void capturedPayment() {
		bank.willAnswer(new AcquirerAnswer.Approved("order-1"));
		apiKey = "sk_test_" + UUID.randomUUID();
		merchantId = newMerchant(apiKey);
		paymentId = newPayment(merchantId, "CAPTURED", "order-1");
	}

	@Test
	void theBankGetsTheReferenceAndTheSavedAmount() {
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = refund(paymentId, idempotencyKey, FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(bank.refunds()).containsExactly(new RefundRequest(paymentId, "order-1", 10000, "EUR"));
		assertThat(eventStatuses(paymentId)).as("saved before the bank was called").startsWith("REFUNDING");
		assertThat(paymentOfKey(idempotencyKey)).isEqualTo(paymentId);
	}

	@Test
	void anApprovedRefundEndsRefundedAndKeepsTheReference() {
		bank.willAnswer(new AcquirerAnswer.Approved("another-reference"));

		MvcTestResult result = refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("REFUNDED");
		assertThat(statusOf(paymentId)).isEqualTo("REFUNDED");
		assertThat(referenceOf(paymentId)).isEqualTo("order-1");
		assertThat(eventStatuses(paymentId)).containsExactly("REFUNDING", "REFUNDED");
		assertThat(refundsOf(paymentId)).containsExactly("10000 REFUNDED");
	}

	/** One refund per payment, for part of the amount too: the bank gets what the shop asked for. */
	@Test
	void aPartialRefundReturnsOnlyTheRequestedAmount() {
		MvcTestResult result = refund(paymentId, UUID.randomUUID().toString(), """
				{"amount": 2500}
				""");

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(bank.refunds()).containsExactly(new RefundRequest(paymentId, "order-1", 2500, "EUR"));
		assertThat(statusOf(paymentId)).isEqualTo("REFUNDED");
		assertThat(refundsOf(paymentId)).containsExactly("2500 REFUNDED");
	}

	/** The bank returned nothing, so the money is still captured: the shop can try again. */
	@ParameterizedTest
	@MethodSource("refusals")
	void aRefusedRefundGoesBackToCaptured(AcquirerAnswer refusal) {
		bank.willAnswer(refusal);

		MvcTestResult result = refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CAPTURED");
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(referenceOf(paymentId)).as("a refusal doesn't erase it").isEqualTo("order-1");
		assertThat(eventStatuses(paymentId)).containsExactly("REFUNDING", "CAPTURED");
		assertThat(refundsOf(paymentId)).containsExactly("10000 FAILED");
	}

	static Stream<AcquirerAnswer> refusals() {
		return Stream.of(new AcquirerAnswer.Declined("0190"), new AcquirerAnswer.Rejected("SIS0218"));
	}

	@Test
	void aRefusedRefundCanBeTriedAgainWithANewKey() {
		bank.willAnswer(new AcquirerAnswer.Declined("0190"));
		refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);

		bank.willAnswer(new AcquirerAnswer.Approved("order-1"));
		MvcTestResult second = refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(second).hasStatus(HttpStatus.OK);
		assertThat(statusOf(paymentId)).isEqualTo("REFUNDED");
		assertThat(bank.refunds()).hasSize(1);
		assertThat(eventStatuses(paymentId)).containsExactly("REFUNDING", "CAPTURED", "REFUNDING", "REFUNDED");
		assertThat(refundsOf(paymentId)).containsExactly("10000 FAILED", "10000 REFUNDED");
	}

	/** The bank may have returned the money: the payment must look neither refunded nor captured. */
	@Test
	void aRefundWithNoAnswerStaysRefunding() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());

		MvcTestResult result = refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("REFUNDING");
		assertThat(statusOf(paymentId)).isEqualTo("REFUNDING");
		assertThat(eventStatuses(paymentId)).containsExactly("REFUNDING");
		assertThat(refundsOf(paymentId)).containsExactly("10000 REFUNDING");
	}

	@Test
	void aRetryAfterTheRefundGetsItsResultAndTheBankIsCalledOnce() {
		String idempotencyKey = UUID.randomUUID().toString();

		refund(paymentId, idempotencyKey, FULL_AMOUNT);
		MvcTestResult retry = refund(paymentId, idempotencyKey, FULL_AMOUNT);

		assertThat(retry).hasStatus(HttpStatus.OK);
		assertThat(retry).bodyJson().extractingPath("$.status").isEqualTo("REFUNDED");
		assertThat(bank.refunds()).hasSize(1);
		assertThat(refundsOf(paymentId)).as("a retry adds no row").containsExactly("10000 REFUNDED");
	}

	@Test
	void theSameKeyWithAnotherAmountGets422() {
		String idempotencyKey = UUID.randomUUID().toString();
		refund(paymentId, idempotencyKey, FULL_AMOUNT);

		MvcTestResult reused = refund(paymentId, idempotencyKey, """
				{"amount": 2500}
				""");

		assertThat(reused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(bank.refunds()).hasSize(1);
		assertThat(refundsOf(paymentId)).containsExactly("10000 REFUNDED");
	}

	/** After an unknown outcome the money may be back on the card: asking again could return it twice. */
	@Test
	void aRetryWhileRefundingGets409AndTheBankIsCalledOnce() {
		bank.willAnswer(new AcquirerAnswer.NoAnswer());
		String idempotencyKey = UUID.randomUUID().toString();

		refund(paymentId, idempotencyKey, FULL_AMOUNT);
		MvcTestResult retry = refund(paymentId, idempotencyKey, FULL_AMOUNT);

		assertThat(retry).hasStatus(HttpStatus.CONFLICT);
		assertThat(retry).bodyJson().extractingPath("$.message")
				.isEqualTo("This payment is still being refunded. Please wait a moment and try again.");
		assertThat(bank.refunds()).hasSize(1);
	}

	@Test
	void aSecondRefundWithANewKeyGets409() {
		refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);
		MvcTestResult second = refund(paymentId, UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(second).hasStatus(HttpStatus.CONFLICT);
		assertThat(bank.refunds()).hasSize(1);
	}

	/** Many refunds of one payment at the same time, each with its own key: the money goes back once. */
	@Test
	void refundsAtTheSameTimeReturnTheMoneyOnce() throws Exception {
		int requests = 8;
		CountDownLatch start = new CountDownLatch(1);
		List<Future<MvcTestResult>> results = new ArrayList<>();

		try (ExecutorService threads = Executors.newFixedThreadPool(requests)) {
			for (int i = 0; i < requests; i++) {
				String idempotencyKey = UUID.randomUUID().toString();
				results.add(threads.submit(() -> {
					start.await();
					return refund(paymentId, idempotencyKey, FULL_AMOUNT);
				}));
			}
			start.countDown();

			List<Integer> statuses = new ArrayList<>();
			for (Future<MvcTestResult> result : results) {
				statuses.add(result.get().getResponse().getStatus());
			}

			assertThat(statuses).containsOnlyOnce(HttpStatus.OK.value());
			assertThat(statuses).filteredOn(status -> status != HttpStatus.OK.value())
					.containsOnly(HttpStatus.CONFLICT.value());
		}

		assertThat(bank.refunds()).hasSize(1);
		assertThat(statusOf(paymentId)).isEqualTo("REFUNDED");
		assertThat(eventStatuses(paymentId)).containsExactly("REFUNDING", "REFUNDED");
		assertThat(refundsOf(paymentId)).containsExactly("10000 REFUNDED");
	}

	@ParameterizedTest
	@ValueSource(strings = { "CREATED", "AUTHORIZING", "AUTHORIZED", "CAPTURING", "VOIDING", "VOIDED",
			"REFUNDING", "REFUNDED", "REFUND_FAILED", "FAILED" })
	void onlyACapturedPaymentCanBeRefunded(String status) {
		UUID payment = newPayment(merchantId, status, "order-2");
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = refund(payment, idempotencyKey, FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(statusOf(payment)).isEqualTo(status);
		assertThat(bank.refunds()).isEmpty();
		assertThat(keyIsSaved(idempotencyKey)).as("a refused request doesn't use up its key").isFalse();
		assertThat(refundsOf(payment)).isEmpty();
	}

	/**
	 * More than the captured amount, zero or a negative amount is refused before anything is saved.
	 * 10000.5 must not become 10000: a decimal is not an amount in minor units.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "10001", "0", "-10000", "10000.5" })
	void anAmountOverTheCapturedOneOrNotPositiveGets400(String amount) {
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = refund(paymentId, idempotencyKey, """
				{"amount": %s}
				""".formatted(amount));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(bank.refunds()).isEmpty();
		assertThat(keyIsSaved(idempotencyKey)).as("a refused request doesn't use up its key").isFalse();
		assertThat(refundsOf(paymentId)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"amount\": null}", "" })
	void aMissingAmountGets400(String body) {
		MvcTestResult result = refund(paymentId, UUID.randomUUID().toString(), body);

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(bank.refunds()).isEmpty();
	}

	/** With the same hash as the capture, the refund would look like its retry and get a 200. */
	@Test
	void theKeyThatCapturedThePaymentCannotRefundIt() {
		UUID authorized = newPayment(merchantId, "AUTHORIZED", "order-2");
		String idempotencyKey = UUID.randomUUID().toString();
		assertThat(mvc.post().uri("/api/v1/payment/{id}/capture", authorized)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.exchange()).hasStatus(HttpStatus.OK);

		MvcTestResult result = refund(authorized, idempotencyKey, FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(statusOf(authorized)).isEqualTo("CAPTURED");
		assertThat(bank.refunds()).isEmpty();
	}

	@Test
	void aKeyUsedForAnotherPaymentGets422() {
		UUID secondPayment = newPayment(merchantId, "CAPTURED", "order-2");
		String idempotencyKey = UUID.randomUUID().toString();

		refund(paymentId, idempotencyKey, FULL_AMOUNT);
		MvcTestResult reused = refund(secondPayment, idempotencyKey, FULL_AMOUNT);

		assertThat(reused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(statusOf(secondPayment)).isEqualTo("CAPTURED");
		assertThat(bank.refunds()).hasSize(1);
	}

	@Test
	void aPaymentThatDoesNotExistGets404() {
		MvcTestResult result = refund(UUID.randomUUID(), UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(bank.refunds()).isEmpty();
	}

	@Test
	void anotherShopsPaymentGets404AndDoesNotMove() {
		UUID otherShop = newMerchant("sk_test_" + UUID.randomUUID());
		UUID otherPayment = newPayment(otherShop, "CAPTURED", "order-2");

		MvcTestResult result = refund(otherPayment, UUID.randomUUID().toString(), FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(statusOf(otherPayment)).isEqualTo("CAPTURED");
		assertThat(bank.refunds()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 256 })
	void aKeyThatIsEmptyOrTooLongGets400(int length) {
		MvcTestResult result = refund(paymentId, "k".repeat(length), FULL_AMOUNT);

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(bank.refunds()).isEmpty();
	}

	@Test
	void aRequestWithoutKeyGets400() {
		MvcTestResult result = mvc.post().uri("/api/v1/payment/{id}/refund", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content(FULL_AMOUNT)
				.exchange();

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(bank.refunds()).isEmpty();
	}

	private MvcTestResult refund(UUID payment, String idempotencyKey, String body) {
		return mvc.post().uri("/api/v1/payment/{id}/refund", payment)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body)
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

	/** Each refund of the payment as "amount status", oldest first. */
	private List<String> refundsOf(UUID payment) {
		return jdbcClient.sql("SELECT amount || ' ' || status FROM payment_refund WHERE payment_order_id = :id ORDER BY id")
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
