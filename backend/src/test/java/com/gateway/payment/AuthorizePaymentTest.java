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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import com.gateway.TestRepository;
import com.gateway.TestcontainersConfiguration;
import com.gateway.acquirer.FakeAcquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class AuthorizePaymentTest {

	private final MockMvcTester mvc;
	private final TestRepository testRepository;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID paymentId;

	AuthorizePaymentTest(@Autowired MockMvcTester mvc, @Autowired TestRepository testRepository, @Autowired FakeAcquirer bank) {
		this.mvc = mvc;
		this.testRepository = testRepository;
		this.bank = bank;
	}

	@BeforeEach
	void newPayment() {
		apiKey = "sk_test_" + UUID.randomUUID();
		UUID merchantId = testRepository.newMerchant(apiKey);
		paymentId = testRepository.newPayment(merchantId, "CREATED", null);
	}

	static Stream<Arguments> bankAnswers() {
		return Stream.of(
				Arguments.of(new AcquirerAnswer.Approved("ref-1"), "AUTHORIZED", "ref-1", List.of("AUTHORIZING", "AUTHORIZED")),
				Arguments.of(new AcquirerAnswer.Declined("0190"), "FAILED", null, List.of("AUTHORIZING", "FAILED")),
				Arguments.of(new AcquirerAnswer.Rejected("SIS0218"), "FAILED", null, List.of("AUTHORIZING", "FAILED")),
				// Nothing is held. FAILED until REQUIRES_ACTION and the shopper's return exist (milestone 3b)
				Arguments.of(new AcquirerAnswer.ChallengeRequired("https://acs.example/challenge", "creq"), "FAILED", null,
						List.of("AUTHORIZING", "FAILED")),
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
		assertThat(testRepository.statusOf(paymentId)).isEqualTo(status);
		assertThat(testRepository.referenceOf(paymentId)).isEqualTo(reference);
		assertThat(testRepository.eventStatuses(paymentId)).containsExactlyElementsOf(events);
	}

	@Test
	void theBankGetsTheSavedAmountAndTheCardAndBrowserOfTheRequest() {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		authorize(UUID.randomUUID().toString());

		assertThat(bank.requests()).containsExactly(
				new AuthorizationRequest(paymentId, 10000, "EUR", "4548810000000003", 12, 2049, "012",
						new AuthorizationRequest.Browser("text/html", "Mozilla/5.0", "es-ES", false, true, 24, 900, 1440, -60)));
	}

	/** The check runs before AUTHORIZING is saved: after it, a missing browser would leave the payment stuck. */
	@ParameterizedTest
	@MethodSource("incompleteBrowsers")
	void aMissingOrIncompleteBrowserGets400AndNothingMoves(String browser) {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		MvcTestResult result = authorize(UUID.randomUUID().toString(), """
				{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012"%s}
				""".formatted(browser));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson().extractingPath("$.message")
				.asString().startsWith("The browser data is missing or incomplete");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CREATED");
		assertThat(testRepository.eventStatuses(paymentId)).isEmpty();
		assertThat(bank.requests()).isEmpty();
	}

	static Stream<String> incompleteBrowsers() {
		String numbers = "\"javaEnabled\": false, \"javascriptEnabled\": true, \"colorDepth\": 24, "
				+ "\"screenHeight\": 900, \"screenWidth\": 1440, \"timeZoneOffset\": -60";
		return Stream.of(
				"",
				", \"browser\": null",
				", \"browser\": {\"acceptHeader\": \"text/html\", \"language\": \"es-ES\", " + numbers + "}",
				", \"browser\": {\"acceptHeader\": \"text/html\", \"userAgent\": \" \", \"language\": \"es-ES\", " + numbers + "}",
				", \"browser\": {\"userAgent\": \"Mozilla/5.0\", \"language\": \"es-ES\", " + numbers + "}",
				", \"browser\": {\"acceptHeader\": \"text/html\", \"userAgent\": \"Mozilla/5.0\", " + numbers + "}");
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

	/** Jackson refuses a missing number while it reads the body, before the payment can move. */
	@Test
	void aBrowserWithoutItsScreenSizeGets400AndNothingMoves() {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		MvcTestResult result = authorize(UUID.randomUUID().toString(), """
				{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012",
				 "browser": {"acceptHeader": "text/html", "userAgent": "Mozilla/5.0", "language": "es-ES",
				             "javaEnabled": false, "javascriptEnabled": true, "colorDepth": 24, "timeZoneOffset": -60}}
				""");

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CREATED");
		assertThat(testRepository.referenceOf(paymentId)).isNull();
		assertThat(testRepository.eventStatuses(paymentId)).isEmpty();
		assertThat(bank.requests()).isEmpty();
	}

	private MvcTestResult authorize(String idempotencyKey) {
		return authorize(idempotencyKey, """
				{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012",
				 "browser": {"acceptHeader": "text/html", "userAgent": "Mozilla/5.0", "language": "es-ES",
				             "javaEnabled": false, "javascriptEnabled": true, "colorDepth": 24,
				             "screenHeight": 900, "screenWidth": 1440, "timeZoneOffset": -60}}
				""");
	}

	private MvcTestResult authorize(String idempotencyKey, String body) {
		return mvc.post().uri("/api/v1/payment/{id}/authorize", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", idempotencyKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body)
				.exchange();
	}

}
