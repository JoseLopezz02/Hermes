package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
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
import com.gateway.acquirer.application.ChallengeCompletion;
import com.jayway.jsonpath.JsonPath;


@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class ChallengeTest {

	private static final String ACS_URL = "https://acs.example/challenge?session=1&step=2";
	private static final String CREQ = "eyJtZXNzYWdlVHlwZSI6IkNSZXEifQ";
	private static final String RETURN_URL = "https://shop.example/return?order=42";

	private final MockMvcTester mvc;
	private final TestRepository testRepository;
	private final FakeAcquirer bank;

	private String apiKey;
	private UUID paymentId;
	private String token;

	ChallengeTest(@Autowired MockMvcTester mvc, @Autowired TestRepository testRepository, @Autowired FakeAcquirer bank) {
		this.mvc = mvc;
		this.testRepository = testRepository;
		this.bank = bank;
	}

	/** Each test starts with a payment in REQUIRED_ACTION: its card in the vault, its token in the URL the shop got. */
	@BeforeEach
	void paymentWaitingForTheShopper() throws Exception {
		apiKey = "sk_test_" + UUID.randomUUID();
		UUID merchantId = testRepository.newMerchant(apiKey);
		paymentId = testRepository.newPayment(merchantId, "CREATED", null);

		bank.willAnswer(new AcquirerAnswer.ChallengeRequired(ACS_URL, CREQ, "2.2.0"));
		MvcTestResult authorized = authorize();
		assertThat(authorized).hasStatus(HttpStatus.OK);

		String redirectUrl = JsonPath.read(authorized.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.redirectUrl");
		token = redirectUrl.substring(redirectUrl.lastIndexOf('/') + 1);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("REQUIRED_ACTION");
	}

	// The gateway's page

	@Test
	void thePagePostsTheCReqToTheIssuersPage() {
		MvcTestResult page = mvc.get().uri("/api/3ds/challenge/{token}", token).exchange();

		assertThat(page).hasStatus(HttpStatus.OK);
		assertThat(page).hasContentTypeCompatibleWith(MediaType.TEXT_HTML);
		assertThat(page).bodyText()
				.contains("<form method=\"post\" action=\"https://acs.example/challenge?session=1&amp;step=2\">")
				.contains("<input type=\"hidden\" name=\"creq\" value=\"" + CREQ + "\">");
		assertThat(page).headers().hasValue(HttpHeaders.CACHE_CONTROL, "no-store");
		assertThat(page).headers().hasValue("Referrer-Policy", "no-referrer");
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("REQUIRED_ACTION");
	}

	@Test
	void anUnknownTokenGets404AndNothingMoves() {
		assertThat(mvc.get().uri("/api/3ds/challenge/{token}", "not-a-token").exchange()).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(notification("not-a-token", "cres", "the-cres")).hasStatus(HttpStatus.NOT_FOUND);

		assertThat(testRepository.statusOf(paymentId)).isEqualTo("REQUIRED_ACTION");
		assertThat(bank.completions()).isEmpty();
	}

	@Test
	void afterTheChallengeThePageSendsTheShopperBackToTheShop() {
		notification(token, "cres", "the-cres");

		MvcTestResult page = mvc.get().uri("/api/3ds/challenge/{token}", token).exchange();

		assertThat(page).hasStatus(HttpStatus.SEE_OTHER);
		assertThat(page).headers().hasValue(HttpHeaders.LOCATION, RETURN_URL + "&paymentId=" + paymentId);
		assertThat(bank.completions()).hasSize(1);
	}

	@Test
	void anExpiredChallengesPageSendsTheShopperBackAndFailsThePayment() {
		testRepository.expireChallenge(paymentId);

		MvcTestResult page = mvc.get().uri("/api/3ds/challenge/{token}", token).exchange();

		assertThat(page).hasStatus(HttpStatus.SEE_OTHER);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("FAILED");
		assertThat(testRepository.cardTokenOf(paymentId)).isNull();
	}

	// The shopper's return with the CRes

	/** The bank gets the card from the vault, the saved amount, the CRes as posted and the challenge's version. */
	@Test
	void theResultGoesToTheBankWithTheCardFromTheVault() {
		bank.willAnswerAfterChallenge(new AcquirerAnswer.Approved("ref-9"));
		UUID cardToken = testRepository.cardTokenOf(paymentId);

		MvcTestResult back = notification(token, "cres", "the-cres");

		assertThat(back).hasStatus(HttpStatus.SEE_OTHER);
		assertThat(back).headers().hasValue(HttpHeaders.LOCATION, RETURN_URL + "&paymentId=" + paymentId);
		assertThat(bank.completions()).containsExactly(new ChallengeCompletion(
				paymentId, 10000, "EUR", "4548810000000003", 12, 2049, "012", "the-cres", "2.2.0"));
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(testRepository.referenceOf(paymentId)).isEqualTo("ref-9");
		assertThat(testRepository.eventStatuses(paymentId))
				.containsExactly("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING", "AUTHORIZED");
		assertThat(testRepository.vaultHas(cardToken)).as("card still in the vault").isFalse();
		assertThat(testRepository.cardTokenOf(paymentId)).isNull();
	}

	static Stream<Arguments> bankAnswersAfterTheChallenge() {
		return Stream.of(
				Arguments.of(new AcquirerAnswer.Declined("0184"), "FAILED", List.of("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING", "FAILED")),
				Arguments.of(new AcquirerAnswer.Rejected("SIS0594"), "FAILED", List.of("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING", "FAILED")),
				// Nothing is held while a challenge is asked for, and a second one can't reach the shopper
				Arguments.of(new AcquirerAnswer.ChallengeRequired(ACS_URL, CREQ, "2.2.0"), "FAILED",
						List.of("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING", "FAILED")),
				// The bank may have approved it: the payment must not look finished
				Arguments.of(new AcquirerAnswer.NoAnswer(), "AUTHORIZING", List.of("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING")));
	}

	/** Whatever the bank answers, the authorization was sent: the card and its CVV are forgotten. */
	@ParameterizedTest
	@MethodSource("bankAnswersAfterTheChallenge")
	void savesWhatTheBankAnsweredAndForgetsTheCard(AcquirerAnswer answer, String status, List<String> events) {
		bank.willAnswerAfterChallenge(answer);
		UUID cardToken = testRepository.cardTokenOf(paymentId);

		MvcTestResult back = notification(token, "cres", "the-cres");

		assertThat(back).hasStatus(HttpStatus.SEE_OTHER);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo(status);
		assertThat(testRepository.referenceOf(paymentId)).isNull();
		assertThat(testRepository.eventStatuses(paymentId)).containsExactlyElementsOf(events);
		assertThat(testRepository.vaultHas(cardToken)).as("card still in the vault").isFalse();
	}

	/** Redsys's page calls the field CRES; its JSON says cres. Which one its test page posts is not verified. */
	@Test
	void theFieldIsReadInCapitalsToo() {
		notification(token, "CRES", "the-cres");

		assertThat(bank.completions()).extracting(ChallengeCompletion::cres).containsExactly("the-cres");
	}

	@Test
	void aReturnWithoutTheCResGets400AndNothingMoves() {
		UUID cardToken = testRepository.cardTokenOf(paymentId);

		assertThat(notification(token, "other", "value")).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(notification(token, "cres", " ")).hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(testRepository.statusOf(paymentId)).isEqualTo("REQUIRED_ACTION");
		assertThat(testRepository.vaultHas(cardToken)).isTrue();
		assertThat(bank.completions()).isEmpty();
	}

	@Test
	void aSecondReturnDoesNotCallTheBankAgain() {
		notification(token, "cres", "the-cres");
		MvcTestResult second = notification(token, "cres", "the-cres");

		assertThat(second).hasStatus(HttpStatus.SEE_OTHER);
		assertThat(bank.completions()).hasSize(1);
		assertThat(testRepository.eventStatuses(paymentId))
				.containsExactly("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING", "AUTHORIZED");
	}

	/** Many returns at the same moment: one wins the move out of REQUIRED_ACTION, and the bank is asked once. */
	@Test
	void returnsAtTheSameTimeCallTheBankOnce() throws Exception {
		List<Callable<MvcTestResult>> returns = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			returns.add(() -> notification(token, "cres", "the-cres"));
		}

		List<Integer> statuses = AllAtOnce.statuses(returns);

		assertThat(statuses).containsOnly(HttpStatus.SEE_OTHER.value());
		assertThat(bank.completions()).hasSize(1);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("AUTHORIZED");
		assertThat(testRepository.eventStatuses(paymentId))
				.containsExactly("AUTHORIZING", "REQUIRED_ACTION", "AUTHORIZING", "AUTHORIZED");
	}

	/** Too late: FAILED (José, 2026-12-22). Nothing is held while a challenge waits, so the bank isn't called. */
	@Test
	void anExpiredChallengeFailsWithoutCallingTheBank() {
		testRepository.expireChallenge(paymentId);
		UUID cardToken = testRepository.cardTokenOf(paymentId);

		MvcTestResult back = notification(token, "cres", "the-cres");

		assertThat(back).hasStatus(HttpStatus.SEE_OTHER);
		assertThat(back).headers().hasValue(HttpHeaders.LOCATION, RETURN_URL + "&paymentId=" + paymentId);
		assertThat(testRepository.statusOf(paymentId)).isEqualTo("FAILED");
		assertThat(testRepository.eventStatuses(paymentId)).containsExactly("AUTHORIZING", "REQUIRED_ACTION", "FAILED");
		assertThat(testRepository.vaultHas(cardToken)).isFalse();
		assertThat(bank.completions()).isEmpty();
	}

	// The shop reads the result with its key

	@Test
	void theShopReadsTheResultWithItsKeyNotFromTheBrowser() {
		bank.willAnswerAfterChallenge(new AcquirerAnswer.Approved("ref-9"));
		notification(token, "cres", "the-cres");

		MvcTestResult payment = mvc.get().uri("/api/v1/payment/{id}", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.exchange();
		assertThat(payment).hasStatus(HttpStatus.OK);
		assertThat(payment).bodyJson().extractingPath("$.status").isEqualTo("AUTHORIZED");

		String otherShop = "sk_test_" + UUID.randomUUID();
		testRepository.newMerchant(otherShop);
		assertThat(mvc.get().uri("/api/v1/payment/{id}", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + otherShop)
				.exchange()).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(mvc.get().uri("/api/v1/payment/{id}", paymentId).exchange()).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	private MvcTestResult authorize() {
		return mvc.post().uri("/api/v1/payment/{id}/authorize", paymentId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"cardNumber": "4548810000000003", "expiryMonth": 12, "expiryYear": 2049, "cvc": "012",
						 "browser": {"acceptHeader": "text/html", "userAgent": "Mozilla/5.0", "language": "es-ES",
						             "javaEnabled": false, "javascriptEnabled": true, "colorDepth": 24,
						             "screenHeight": 900, "screenWidth": 1440, "timeZoneOffset": -60},
						 "returnUrl": "%s"}
						""".formatted(RETURN_URL))
				.exchange();
	}

	/** What the issuer's page makes the browser send: a form post, from another site, with no key. */
	private MvcTestResult notification(String token, String field, String value) {
		return mvc.post().uri("/api/3ds/notification/{token}", token)
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.formField(field, value)
				.exchange();
	}
}
