package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.gateway.TestRepository;
import com.gateway.TestcontainersConfiguration;
import com.gateway.acquirer.FakeAcquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.CaptureRequest;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class CapturePaymentTest {

	private final MockMvcTester mvc;
	private final TestRepository testRepository;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID merchantId;
	private UUID paymentId;

	CapturePaymentTest(@Autowired MockMvcTester mvc, @Autowired TestRepository testRepository, @Autowired FakeAcquirer bank) {
		this.mvc = mvc;
		this.testRepository = testRepository;
		this.bank = bank;
	}

	@BeforeEach
	void authorizedPayment() {
		bank.willAnswer(new AcquirerAnswer.Approved("order-1"));
		apiKey = "sk_test_" + UUID.randomUUID();
		merchantId = testRepository.newMerchant(apiKey);
		paymentId = testRepository.newPayment(merchantId, "AUTHORIZED", "order-1");
	}

	@Test
	void theBankGetsTheReferenceAndTheSavedAmount() {
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = capture(paymentId, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(bank.captures()).containsExactly(new CaptureRequest(paymentId, "order-1", 10000, "EUR"));
		assertThat(testRepository.eventStatuses(paymentId)).as("saved before the bank was called").startsWith("CAPTURING");
		assertThat(testRepository.paymentOfKey(merchantId, idempotencyKey)).isEqualTo(paymentId);
	}

	@Test
	void anApprovedCaptureEndsCapturedAndKeepsTheAuthorizationsReference() {
		bank.willAnswer(new AcquirerAnswer.Approved("another-reference"));

		MvcTestResult result = capture(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CAPTURED");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(testRepository.referenceOf(paymentId)).as("void and refund send this one to the bank").isEqualTo("order-1");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("CAPTURING", "CAPTURED");
	}

	@ParameterizedTest
	@MethodSource("refusals")
	void aRefusedCaptureEndsFailedAndKeepsTheReference(AcquirerAnswer refusal) {
		bank.willAnswer(refusal);

		MvcTestResult result = capture(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("FAILED");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("FAILED");
		assertThat(testRepository.referenceOf(paymentId)).as("a refusal doesn't erase it").isEqualTo("order-1");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("CAPTURING", "FAILED");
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
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CAPTURING");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("CAPTURING");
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
		UUID payment = testRepository.newPayment(merchantId, status, null);
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = capture(payment, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(testRepository.statusOf(payment)).isEqualTo(status);
		assertThat(bank.captures()).isEmpty();
		assertThat(testRepository.keyIsSaved(merchantId, idempotencyKey)).as("a refused request doesn't use up its key").isFalse();
	}

	@Test
	void aPaymentThatDoesNotExistGets404() {
		MvcTestResult result = capture(UUID.randomUUID(), UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(bank.captures()).isEmpty();
	}

	@Test
	void anotherShopsPaymentGets404AndDoesNotMove() {
		UUID otherShop = testRepository.newMerchant("sk_test_" + UUID.randomUUID());
		UUID otherPayment = testRepository.newPayment(otherShop, "AUTHORIZED", "order-2");

		MvcTestResult result = capture(otherPayment, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(testRepository.statusOf(otherPayment)).isEqualTo("AUTHORIZED");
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
		UUID secondPayment = testRepository.newPayment(merchantId, "AUTHORIZED", "order-2");
		String idempotencyKey = UUID.randomUUID().toString();

		capture(paymentId, idempotencyKey);
		MvcTestResult reused = capture(secondPayment, idempotencyKey);

		assertThat(reused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(testRepository.statusOf(secondPayment)).isEqualTo("AUTHORIZED");
		assertThat(bank.captures()).hasSize(1);
	}

	/** With the same hash as the authorization, the capture would look like its retry and get a 200. */
	@Test
	void theKeyThatAuthorizedThePaymentCannotCaptureIt() {
		UUID created = testRepository.newPayment(merchantId, "CREATED", null);
		String idempotencyKey = UUID.randomUUID().toString();
		authorize(created, idempotencyKey);

		MvcTestResult result = capture(created, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(testRepository.statusOf(created)).isEqualTo("AUTHORIZED");
		assertThat(bank.captures()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 256 })
	void aKeyThatIsEmptyOrTooLongGets400(int length) {
		MvcTestResult result = capture(paymentId, "k".repeat(length));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("AUTHORIZED");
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

	/**
	 * Many captures of one payment at the same time, each with its own key: exactly one moves it out of
	 * AUTHORIZED, and the bank takes the money once. The others get 409 before any bank call.
	 */
	@Test
	void capturesAtTheSameTimeTakeTheMoneyOnce() throws Exception {
		List<Callable<MvcTestResult>> requests = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			String idempotencyKey = UUID.randomUUID().toString();
			requests.add(() -> capture(paymentId, idempotencyKey));
		}

		List<Integer> statuses = AllAtOnce.statuses(requests);

		assertThat(statuses).containsOnlyOnce(HttpStatus.OK.value());
		assertThat(statuses).filteredOn(status -> status != HttpStatus.OK.value())
				.containsOnly(HttpStatus.CONFLICT.value());
		assertThat(bank.captures()).hasSize(1);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("CAPTURING", "CAPTURED");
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
						{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012",
						 "browser": {"acceptHeader": "text/html", "userAgent": "Mozilla/5.0", "language": "es-ES",
						             "javaEnabled": false, "javascriptEnabled": true, "colorDepth": 24,
						             "screenHeight": 900, "screenWidth": 1440, "timeZoneOffset": -60},
						 "returnUrl": "https://shop.example/return"}
						""")
				.exchange()).hasStatus(HttpStatus.OK);
	}

}
