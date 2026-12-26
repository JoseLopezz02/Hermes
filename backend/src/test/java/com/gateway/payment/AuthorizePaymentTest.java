package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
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
import com.gateway.util.HashUtil;
import com.jayway.jsonpath.JsonPath;
import com.gateway.vault.config.VaultKeys;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class AuthorizePaymentTest {

	private final MockMvcTester mvc;
	private final TestRepository testRepository;
	private final FakeAcquirer bank;
	private final VaultKeys vaultKeys;

	private String apiKey;
	private UUID paymentId;

	AuthorizePaymentTest(@Autowired MockMvcTester mvc, @Autowired TestRepository testRepository, @Autowired FakeAcquirer bank,
			@Autowired VaultKeys vaultKeys) {
		this.mvc = mvc;
		this.testRepository = testRepository;
		this.bank = bank;
		this.vaultKeys = vaultKeys;
	}

	@BeforeEach
	void newPayment() {
		apiKey = "sk_test_" + UUID.randomUUID();
		UUID merchantId = testRepository.newMerchant(apiKey);
		paymentId = testRepository.newPayment(merchantId, "CREATED", null);
	}

	static Stream<Arguments> bankAnswers() {
		return Stream.of(
				Arguments.of(new AcquirerAnswer.Approved("ref-1"), "AUTHORIZED", "ref-1", List.of("AUTHORIZING", "AUTHORIZED"), false),
				Arguments.of(new AcquirerAnswer.Declined("0190"), "FAILED", null, List.of("AUTHORIZING", "FAILED"), false),
				Arguments.of(new AcquirerAnswer.Rejected("SIS0218"), "FAILED", null, List.of("AUTHORIZING", "FAILED"), false),
				// Nothing is held yet; the card waits in the vault for the authorization after the challenge
				Arguments.of(new AcquirerAnswer.ChallengeRequired("https://acs.example/challenge", "creq", "2.2.0"), "REQUIRED_ACTION", null,
						List.of("AUTHORIZING", "REQUIRED_ACTION"), true),
				// The bank may have approved it: the payment must not look finished
				Arguments.of(new AcquirerAnswer.NoAnswer(), "AUTHORIZING", null, List.of("AUTHORIZING"), false));
	}

	@ParameterizedTest
	@MethodSource("bankAnswers")
	void savesWhatTheBankAnswered(AcquirerAnswer answer, String status, String reference, List<String> events, boolean cardKept) {
		bank.willAnswer(answer);

		MvcTestResult result = authorize(UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo(status);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo(status);
		assertThat(testRepository.referenceOf(paymentId)).isEqualTo(reference);
		assertThat(testRepository.eventStatuses(paymentId)).containsExactlyElementsOf(events);
		assertThat(testRepository.cardTokenOf(paymentId) != null).as("card kept in the vault").isEqualTo(cardKept);
	}

	/** The test decrypts the row itself: the vault has no open() yet, and its own code must not judge itself. */
	@Test
	void aChallengeKeepsTheCardEncryptedForItsPaymentOnly() throws Exception {
		bank.willAnswer(new AcquirerAnswer.ChallengeRequired("https://acs.example/challenge", "creq", "2.2.0"));

		authorize(UUID.randomUUID().toString());

		UUID token = testRepository.cardTokenOf(paymentId);
		TestRepository.VaultRow row = testRepository.vaultRow(token);

		assertThat(row.iv()).hasSize(12);
		assertThat(row.keyVersion()).isEqualTo((short) 1);
		assertThat(Duration.between(row.createdAt(), row.expiresAt())).isEqualTo(Duration.ofMinutes(15));
		assertThat(new String(decrypt(row, token), StandardCharsets.UTF_8)).isEqualTo("4548810000000003|12|2049|012");

		// The token is the AAD: the same ciphertext under another payment's token doesn't open
		assertThatThrownBy(() -> decrypt(row, UUID.randomUUID())).isInstanceOf(AEADBadTagException.class);
	}

	private byte[] decrypt(TestRepository.VaultRow row, UUID aadToken) throws Exception {
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, vaultKeys.keyFor(row.keyVersion()), new GCMParameterSpec(128, row.iv()));
		cipher.updateAAD(aadToken.toString().getBytes(StandardCharsets.UTF_8));
		return cipher.doFinal(row.ciphertext());
	}

	@Test
	void theBankGetsTheSavedAmountAndTheCardAndBrowserOfTheRequest() {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		authorize(UUID.randomUUID().toString());

		assertThat(bank.requests()).hasSize(1);
		AuthorizationRequest sent = bank.requests().getFirst();
		assertThat(sent).usingRecursiveComparison().ignoringFields("notificationUrl").isEqualTo(
				new AuthorizationRequest(paymentId, 10000, "EUR", "4548810000000003", 12, 2049, "012",
						new AuthorizationRequest.Browser("text/html", "Mozilla/5.0", "es-ES", false, true, 24, 900, 1440, -60),
						null));
		assertThat(sent.notificationUrl()).matches("http://localhost:8080/api/3ds/notification/[A-Za-z0-9_-]{43}");
	}

	/**
	 * The shop gets the gateway's page, not the issuer's. Its token is the one in the notificationURL the bank
	 * got, and the database holds only its hash.
	 */
	@Test
	void aChallengeAnswersWithTheGatewaysPageAndSavesOnlyTheTokensHash() throws Exception {
		bank.willAnswer(new AcquirerAnswer.ChallengeRequired("https://acs.example/challenge", "the-creq", "2.2.0"));

		MvcTestResult result = authorize(UUID.randomUUID().toString());

		assertThat(result).hasStatus(HttpStatus.OK);
		String redirectUrl = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.redirectUrl");
		assertThat(redirectUrl).matches("http://localhost:8080/api/3ds/challenge/[A-Za-z0-9_-]{43}");
		String token = redirectUrl.substring(redirectUrl.lastIndexOf('/') + 1);
		assertThat(bank.requests().getFirst().notificationUrl()).isEqualTo("http://localhost:8080/api/3ds/notification/" + token);

		TestRepository.ChallengeRow challenge = testRepository.challengeOf(paymentId);
		assertThat(challenge.tokenHash()).isEqualTo(HashUtil.sha256(token)).isNotEqualTo(token);
		assertThat(challenge.acsUrl()).isEqualTo("https://acs.example/challenge");
		assertThat(challenge.creq()).isEqualTo("the-creq");
		assertThat(challenge.messageVersion()).isEqualTo("2.2.0");
		assertThat(challenge.returnUrl()).isEqualTo("https://shop.example/return");
		assertThat(Duration.between(challenge.createdAt(), challenge.expiresAt())).isEqualTo(Duration.ofMinutes(15));
	}

	@Test
	void onlyAChallengeHasARedirectUrl() {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		MvcTestResult result = authorize(UUID.randomUUID().toString());

		assertThat(result).bodyJson().doesNotHavePath("$.redirectUrl");
	}

	/** The URL is shown once: only its hash is saved, so a retry can't rebuild it. */
	@Test
	void aRetryAfterAChallengeGetsRequiredActionWithoutTheUrl() {
		bank.willAnswer(new AcquirerAnswer.ChallengeRequired("https://acs.example/challenge", "the-creq", "2.2.0"));
		String idempotencyKey = UUID.randomUUID().toString();

		authorize(idempotencyKey);
		MvcTestResult retry = authorize(idempotencyKey);

		assertThat(retry).hasStatus(HttpStatus.OK);
		assertThat(retry).bodyJson().extractingPath("$.status").isEqualTo("REQUIRED_ACTION");
		assertThat(retry).bodyJson().doesNotHavePath("$.redirectUrl");
		assertThat(bank.requests()).hasSize(1);
	}

	/** Checked before AUTHORIZING is saved: without it, a challenge would have nowhere to send the shopper back. */
	@ParameterizedTest
	@MethodSource("invalidReturnUrls")
	void aMissingOrInvalidReturnUrlGets400AndNothingMoves(String returnUrl) {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		MvcTestResult result = authorize(UUID.randomUUID().toString(), """
				{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012",
				 "browser": {"acceptHeader": "text/html", "userAgent": "Mozilla/5.0", "language": "es-ES",
				             "javaEnabled": false, "javascriptEnabled": true, "colorDepth": 24,
				             "screenHeight": 900, "screenWidth": 1440, "timeZoneOffset": -60}%s}
				""".formatted(returnUrl));

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(result).bodyJson().extractingPath("$.message").asString().startsWith("The returnUrl is not valid");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("CREATED");
		assertThat(testRepository.eventStatuses(paymentId)).isEmpty();
		assertThat(bank.requests()).isEmpty();
	}

	static Stream<String> invalidReturnUrls() {
		return Stream.of(
				"",
				", \"returnUrl\": null",
				", \"returnUrl\": \"\"",
				", \"returnUrl\": \"/return\"",
				", \"returnUrl\": \"shop.example/return\"",
				", \"returnUrl\": \"javascript:alert(1)\"",
				", \"returnUrl\": \"ftp://shop.example/return\"",
				", \"returnUrl\": \"https://shop.example/%s\"".formatted("a".repeat(2049)));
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

	/**
	 * Many authorizations of one payment at the same time, each with its own key: exactly one moves it out of
	 * CREATED, and the bank is asked once. The others get 409 before any bank call.
	 */
	@Test
	void authorizationsAtTheSameTimeCallTheBankOnce() throws Exception {
		bank.willAnswer(new AcquirerAnswer.Approved("ref-1"));

		List<Callable<MvcTestResult>> requests = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			String idempotencyKey = UUID.randomUUID().toString();
			requests.add(() -> authorize(idempotencyKey));
		}

		List<Integer> statuses = AllAtOnce.statuses(requests);

		assertThat(statuses).containsOnlyOnce(HttpStatus.OK.value());
		assertThat(statuses).filteredOn(status -> status != HttpStatus.OK.value())
				.containsOnly(HttpStatus.CONFLICT.value());
		assertThat(bank.requests()).hasSize(1);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("AUTHORIZING", "AUTHORIZED");
	}

	private MvcTestResult authorize(String idempotencyKey) {
		return authorize(idempotencyKey, """
				{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012",
				 "browser": {"acceptHeader": "text/html", "userAgent": "Mozilla/5.0", "language": "es-ES",
				             "javaEnabled": false, "javascriptEnabled": true, "colorDepth": 24,
				             "screenHeight": 900, "screenWidth": 1440, "timeZoneOffset": -60},
				 "returnUrl": "https://shop.example/return"}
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
