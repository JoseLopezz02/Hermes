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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.gateway.TestRepository;
import com.gateway.TestcontainersConfiguration;
import com.gateway.acquirer.FakeAcquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.CancelRequest;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class VoidPaymentTest {

	private final MockMvcTester mvc;
	private final TestRepository testRepository;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID merchantId;
	private UUID paymentId;

	VoidPaymentTest(@Autowired MockMvcTester mvc, @Autowired TestRepository testRepository, @Autowired FakeAcquirer bank) {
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

		MvcTestResult result = voidPayment(paymentId, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(bank.cancels()).containsExactly(new CancelRequest(paymentId, "order-1", 10000, "EUR"));
		assertThat(testRepository.eventStatuses(paymentId)).as("saved before the bank was called").startsWith("VOIDING");
		assertThat(testRepository.paymentOfKey(merchantId, idempotencyKey)).isEqualTo(paymentId);
	}

	@Test
	void anApprovedVoidEndsVoidedAndKeepsTheReference() {
		bank.willAnswer(new AcquirerAnswer.Approved("another-reference"));

		MvcTestResult result = voidPayment(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("VOIDED");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("VOIDED");
		assertThat(testRepository.referenceOf(paymentId)).isEqualTo("order-1");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("VOIDING", "VOIDED");
	}

	/** The bank didn't cancel, so the hold is still there: the shop can capture it or try the void again. */
	@ParameterizedTest
	@MethodSource("refusals")
	void aRefusedVoidGoesBackToAuthorized(AcquirerAnswer refusal) {
		bank.willAnswer(refusal);

		MvcTestResult result = voidPayment(paymentId, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("AUTHORIZED");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(testRepository.referenceOf(paymentId)).as("a refusal doesn't erase it").isEqualTo("order-1");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("VOIDING", "AUTHORIZED");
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
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("VOIDING");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("VOIDING");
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
		UUID payment = testRepository.newPayment(merchantId, status, null);
		String idempotencyKey = UUID.randomUUID().toString();

		MvcTestResult result = voidPayment(payment, idempotencyKey);

		assertThat(result).hasStatus(HttpStatus.CONFLICT);
		assertThat(testRepository.statusOf(payment)).isEqualTo(status);
		assertThat(bank.cancels()).isEmpty();
		assertThat(testRepository.keyIsSaved(merchantId, idempotencyKey)).as("a refused request doesn't use up its key").isFalse();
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
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CAPTURED");
		assertThat(bank.cancels()).isEmpty();
	}

	@Test
	void aKeyUsedForAnotherPaymentGets422() {
		UUID secondPayment = testRepository.newPayment(merchantId, "AUTHORIZED", "order-2");
		String idempotencyKey = UUID.randomUUID().toString();

		voidPayment(paymentId, idempotencyKey);
		MvcTestResult reused = voidPayment(secondPayment, idempotencyKey);

		assertThat(reused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(testRepository.statusOf(secondPayment)).isEqualTo("AUTHORIZED");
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
		UUID otherShop = testRepository.newMerchant("sk_test_" + UUID.randomUUID());
		UUID otherPayment = testRepository.newPayment(otherShop, "AUTHORIZED", "order-2");

		MvcTestResult result = voidPayment(otherPayment, UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(testRepository.statusOf(otherPayment)).isEqualTo("AUTHORIZED");
		assertThat(bank.cancels()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 256 })
	void aKeyThatIsEmptyOrTooLongGets400(int length) {
		MvcTestResult result = voidPayment(paymentId, "k".repeat(length));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("AUTHORIZED");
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

	/**
	 * Captures and voids of one AUTHORIZED payment at the same time, each with its own key: exactly one request
	 * moves it, and the bank hears only that one. A payment both captured and voided would be money taken
	 * from a hold the bank already released.
	 */
	@Test
	void capturesAndVoidsAtTheSameTimeMoveThePaymentOnce() throws Exception {
		List<Callable<MvcTestResult>> requests = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			String captureKey = UUID.randomUUID().toString();
			String voidKey = UUID.randomUUID().toString();
			requests.add(() -> capture(paymentId, captureKey)); // even positions
			requests.add(() -> voidPayment(paymentId, voidKey)); // odd positions
		}

		List<Integer> statuses = AllAtOnce.statuses(requests);

		assertThat(statuses).containsOnlyOnce(HttpStatus.OK.value());
		assertThat(statuses).filteredOn(status -> status != HttpStatus.OK.value())
				.containsOnly(HttpStatus.CONFLICT.value());

		boolean captureWon = statuses.indexOf(HttpStatus.OK.value()) % 2 == 0;
		assertThat(bank.captures()).hasSize(captureWon ? 1 : 0);
		assertThat(bank.cancels()).hasSize(captureWon ? 0 : 1);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo(captureWon ? "CAPTURED" : "VOIDED");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactlyElementsOf(
				captureWon ? List.of("CAPTURING", "CAPTURED") : List.of("VOIDING", "VOIDED"));
	}

	private MvcTestResult capture(UUID payment, String idempotencyKey) {
		return mvc.post().uri("/api/v1/payment/{id}/capture", payment)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.exchange();
	}

	private MvcTestResult voidPayment(UUID payment, String idempotencyKey) {
		return mvc.post().uri("/api/v1/payment/{id}/void", payment)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.exchange();
	}

}
