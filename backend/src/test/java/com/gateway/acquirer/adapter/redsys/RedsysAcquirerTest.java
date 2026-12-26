package com.gateway.acquirer.adapter.redsys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.acquirer.application.ChallengeCompletion;
import com.gateway.acquirer.application.RefundRequest;
import com.gateway.http.ExternalApiService;
import com.gateway.logging.LogLevel;
import com.gateway.logging.LogReason;
import com.gateway.logging.SystemLogModel;
import com.gateway.logging.SystemLogService;
import com.gateway.logging.SystemLogWriter;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The adapter against a small HTTP server that plays Redsys, so each failure can be repeated. */
class RedsysAcquirerTest {

	private static final String KEY = "a-key-only-for-these-tests";
	private static final String CARD = "4548810000000003";
	private static final UUID PAYMENT_ID = UUID.fromString("019b2a52-5a3c-7c1e-9d2f-3b8f0c6d1e2a");
	private static final String ORDER = RedsysAcquirer.orderNumber(PAYMENT_ID);

	// Each payment's own: the gateway adds the challenge's token to the configured one
	private static final String NOTIFICATION_URL = "http://localhost:8080/api/3ds/notification/a-token";
	private static final AuthorizationRequest.Browser BROWSER = new AuthorizationRequest.Browser(
			"text/html", "Mozilla/5.0", "es-ES", false, true, 24, 900, 1440, -60);

	private static final String TRANS_ID = "8de84430-3336-4ff4-b18d-f073b546ccea";
	/** The answer to the card check in the manual's example (v2.1, 5.2.1): 3D Secure 2.1.0, its id and a 3DS Method. */
	private static final String CARD_CONFIGURATION = """
			{"Ds_Order":"%s","Ds_MerchantCode":"999008881","Ds_Terminal":"1","Ds_TransactionType":"1",
			 "Ds_EMV3DS":{"protocolVersion":"%s","threeDSServerTransID":"%s","threeDSInfo":"CardConfiguration",
			              "threeDSMethodURL":"https://sis.redsys.es/sis-simulador-web/threeDsMethod.jsp"}}
			""";
	private static final String ACS_URL = "https://sis.redsys.es/sis-simulador-web/authenticationRequest.jsp";
	private static final String CREQ = "eyJ0aHJlZURTU2VydmVyVHJhbnNJRCI6IjhkZTg0NDMwIn0";

	private final JsonMapper jsonMapper = JsonMapper.builder().build();
	private final RedsysSignature signature = new RedsysSignature(KEY);
	private final SystemLogWriter systemLogWriter = mock(SystemLogWriter.class);
	private final CountDownLatch testEnds = new CountDownLatch(1);

	private HttpServer redsys;
	private RedsysAcquirer acquirer;

	// trataPeticionREST: every operation
	private volatile int httpStatus = 200;
	private volatile String answer = "";
	private volatile boolean silent;
	private volatile boolean hangUp;
	private volatile String receivedPath;
	private volatile String receivedBody;

	// iniciaPeticionREST: the card check before an authorization
	private volatile int cardCheckHttpStatus = 200;
	private volatile String cardCheckAnswer;
	private volatile boolean cardCheckSilent;
	private volatile String cardCheckBody;

	@BeforeEach
	void startRedsys() throws IOException {
		redsys = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		redsys.createContext("/", exchange -> {
			receivedPath = exchange.getRequestURI().getPath();
			receivedBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			if (silent) {
				await(testEnds);
			}
			if (hangUp) {
				exchange.close(); // no status line: the client sees the connection end
				return;
			}
			respond(exchange, httpStatus, answer);
		});
		// The longest matching path wins, so this one takes the card check and "/" the rest
		redsys.createContext("/sis/rest/iniciaPeticionREST", exchange -> {
			cardCheckBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			if (cardCheckSilent) {
				await(testEnds);
			}
			respond(exchange, cardCheckHttpStatus, cardCheckAnswer);
		});
		redsys.start();

		// Unless a test says otherwise, the card uses 3D Secure 2, as Redsys's frictionless test card does
		cardCheckAnswer = signed(ORDER, CARD_CONFIGURATION.formatted(ORDER, "2.1.0", TRANS_ID));

		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory();
		requestFactory.setReadTimeout(Duration.ofMillis(500));
		acquirer = new RedsysAcquirer(
				new ExternalApiService(RestClient.builder().requestFactory(requestFactory)),
				new SystemLogService(systemLogWriter),
				jsonMapper,
				"http://localhost:" + redsys.getAddress().getPort() + "/sis/rest",
				"999008881",
				"1",
				KEY);
	}

	private static void respond(HttpExchange exchange, int status, String answer) throws IOException {
		byte[] body = answer.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "text/plain"); // as the real one does
		exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
		exchange.getResponseBody().write(body);
		exchange.close();
	}

	@AfterEach
	void stopRedsys() {
		testEnds.countDown();
		redsys.stop(0);
	}

	/** First call (manual v2.1, 5.2.1): which 3D Secure the card uses. Only the number: no expiry, no CVV. */
	@Test
	void firstAsksWhich3DSecureTheCardUses() {
		answer = signedAnswer(ORDER, "0000");

		authorize(10000, "EUR");

		JsonNode message = jsonMapper.readTree(cardCheckBody);
		String parameters = message.path("Ds_MerchantParameters").asString();
		assertThat(message.path("Ds_SignatureVersion").asString()).isEqualTo("HMAC_SHA512_V2");
		assertThat(signature.isValid(ORDER, parameters, message.path("Ds_Signature").asString())).isTrue();
		assertThat(jsonMapper.readTree(Base64.getUrlDecoder().decode(parameters))).isEqualTo(jsonMapper.readTree("""
				{
					"DS_MERCHANT_MERCHANTCODE": "999008881",
					"DS_MERCHANT_TERMINAL": "1",
					"DS_MERCHANT_TRANSACTIONTYPE": "1",
					"DS_MERCHANT_ORDER": "%s",
					"DS_MERCHANT_AMOUNT": "10000",
					"DS_MERCHANT_CURRENCY": "978",
					"DS_MERCHANT_PAN": "4548810000000003",
					"DS_MERCHANT_EMV3DS": { "threeDSInfo": "CardData" }
				}
				""".formatted(ORDER)));
	}

	/**
	 * Second call (manual v2.1, 5.2.3), with the same order: the card, the version and id from the first
	 * call, and the browser. Every value is text, as Postman folder 12 sent it when Redsys approved it.
	 */
	@Test
	void thenSendsTheSignedPreauthorizationWith3DSecureAndTheBrowser() {
		answer = signedAnswer(ORDER, "0000");

		authorize(10000, "EUR");

		JsonNode message = jsonMapper.readTree(receivedBody);
		String parameters = message.path("Ds_MerchantParameters").asString();
		assertThat(receivedPath).isEqualTo("/sis/rest/trataPeticionREST");
		assertThat(message.path("Ds_SignatureVersion").asString()).isEqualTo("HMAC_SHA512_V2");
		assertThat(signature.isValid(ORDER, parameters, message.path("Ds_Signature").asString())).isTrue();
		assertThat(jsonMapper.readTree(Base64.getUrlDecoder().decode(parameters))).isEqualTo(jsonMapper.readTree("""
				{
					"DS_MERCHANT_MERCHANTCODE": "999008881",
					"DS_MERCHANT_TERMINAL": "1",
					"DS_MERCHANT_TRANSACTIONTYPE": "1",
					"DS_MERCHANT_ORDER": "%s",
					"DS_MERCHANT_AMOUNT": "10000",
					"DS_MERCHANT_CURRENCY": "978",
					"DS_MERCHANT_PAN": "4548810000000003",
					"DS_MERCHANT_EXPIRYDATE": "4903",
					"DS_MERCHANT_CVV2": "012",
					"DS_MERCHANT_EMV3DS": {
						"threeDSInfo": "AuthenticationData",
						"protocolVersion": "2.1.0",
						"threeDSServerTransID": "%s",
						"threeDSCompInd": "N",
						"notificationURL": "%s",
						"browserAcceptHeader": "text/html",
						"browserUserAgent": "Mozilla/5.0",
						"browserLanguage": "es-ES",
						"browserJavaEnabled": "false",
						"browserJavascriptEnabled": "true",
						"browserColorDepth": "24",
						"browserScreenHeight": "900",
						"browserScreenWidth": "1440",
						"browserTZ": "-60"
					}
				}
				""".formatted(ORDER, TRANS_ID, NOTIFICATION_URL)));
	}

	/** The answer of the manual's example (v2.1, 5.2.3) when the issuer wants the shopper: no Ds_Response. */
	@Test
	void aChallengeGivesTheIssuersPageAndHoldsNothing() {
		answer = signed(ORDER, """
				{"Ds_Amount":"10000","Ds_Currency":"978","Ds_Order":"%s","Ds_TransactionType":"1",
				 "Ds_EMV3DS":{"threeDSInfo":"ChallengeRequest","protocolVersion":"2.1.0","acsURL":"%s","CReq":"%s"}}
				""".formatted(ORDER, ACS_URL, CREQ));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.ChallengeRequired(ACS_URL, CREQ, "2.1.0"));
		verifyNoInteractions(systemLogWriter);
	}

	@Test
	void aChallengeWithoutTheIssuersPageIsRejected() {
		answer = signed(ORDER, """
				{"Ds_Order":"%s","Ds_EMV3DS":{"threeDSInfo":"ChallengeRequest","protocolVersion":"2.1.0","CReq":"%s"}}
				""".formatted(ORDER, CREQ));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("INVALID_CHALLENGE"));
	}

	/** The authorization after the challenge sends the version back: without it the challenge can't end. */
	@Test
	void aChallengeWithoutItsVersionIsRejected() {
		answer = signed(ORDER, """
				{"Ds_Order":"%s","Ds_EMV3DS":{"threeDSInfo":"ChallengeRequest","acsURL":"%s","CReq":"%s"}}
				""".formatted(ORDER, ACS_URL, CREQ));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("INVALID_CHALLENGE"));
	}

	/** The shopper's browser posts to the issuer's page from ours: only a web URL can be its form's action. */
	@ParameterizedTest
	@ValueSource(strings = { "javascript:alert(1)", "/sis-simulador-web/authenticationRequest.jsp", "ftp://acs.example/page" })
	void aChallengeWhosePageIsNotAWebUrlIsRejected(String acsUrl) {
		answer = signed(ORDER, """
				{"Ds_Order":"%s","Ds_EMV3DS":{"threeDSInfo":"ChallengeRequest","protocolVersion":"2.1.0","acsURL":"%s","CReq":"%s"}}
				""".formatted(ORDER, acsUrl, CREQ));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("INVALID_CHALLENGE"));
	}

	/**
	 * Redsys's "Segundo trataPeticion" (pagosonline.redsys.es, "Realizar un pago"): the same order, the card,
	 * its expiry and the CVV again, and the CRes with the challenge's version. No card check first.
	 */
	@Test
	void afterTheChallengeSendsTheCardAndTheCResWithTheSameOrder() {
		answer = signedAnswer(ORDER, "0000");

		assertThat(afterChallenge()).isEqualTo(new AcquirerAnswer.Approved(ORDER));

		JsonNode message = jsonMapper.readTree(receivedBody);
		String parameters = message.path("Ds_MerchantParameters").asString();
		assertThat(receivedPath).isEqualTo("/sis/rest/trataPeticionREST");
		assertThat(cardCheckBody).as("the card check").isNull();
		assertThat(signature.isValid(ORDER, parameters, message.path("Ds_Signature").asString())).isTrue();
		assertThat(jsonMapper.readTree(Base64.getUrlDecoder().decode(parameters))).isEqualTo(jsonMapper.readTree("""
				{
					"DS_MERCHANT_MERCHANTCODE": "999008881",
					"DS_MERCHANT_TERMINAL": "1",
					"DS_MERCHANT_TRANSACTIONTYPE": "1",
					"DS_MERCHANT_ORDER": "%s",
					"DS_MERCHANT_AMOUNT": "10000",
					"DS_MERCHANT_CURRENCY": "978",
					"DS_MERCHANT_PAN": "4548810000000003",
					"DS_MERCHANT_EXPIRYDATE": "4903",
					"DS_MERCHANT_CVV2": "012",
					"DS_MERCHANT_EMV3DS": {
						"threeDSInfo": "ChallengeResponse",
						"protocolVersion": "2.1.0",
						"cres": "the-cres"
					}
				}
				""".formatted(ORDER)));
	}

	@Test
	void afterTheChallengeAnotherResponseIsDeclined() {
		answer = signedAnswer(ORDER, "0184");

		assertThat(afterChallenge()).isEqualTo(new AcquirerAnswer.Declined("0184"));
	}

	/** This call holds the money like the first authorization: a timeout is an unknown outcome. */
	@Test
	void afterTheChallengeATimeoutIsAnUnknownOutcome() {
		silent = true;

		assertThat(afterChallenge()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(savedLog().reason()).isEqualTo(LogReason.ACQUIRER_UNKNOWN_OUTCOME);
	}

	/** The card check holds nothing: a timeout there must not leave the payment waiting as after NoAnswer. */
	@Test
	void aTimeoutInTheCardCheckIsRejectedAndTheAuthorizationIsNeverSent() {
		cardCheckSilent = true;

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_DATA"));
		assertThat(receivedBody).as("the authorization").isNull();
		assertThat(savedLog().reason()).isEqualTo(LogReason.ACQUIRER_REJECTED);
	}

	@ParameterizedTest
	@ValueSource(ints = { 500, 503 })
	void anHttpErrorInTheCardCheckIsRejected(int status) {
		cardCheckHttpStatus = status;
		cardCheckAnswer = "a body that could hold anything";

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_DATA"));
		assertThat(receivedBody).as("the authorization").isNull();
		assertThat(savedLog()).isEqualTo(new SystemLogModel(LogLevel.WARN, LogReason.ACQUIRER_REJECTED, "RedsysAcquirer",
				"No 3D Secure data from Redsys for payment=%s order=%s: HTTP %d".formatted(PAYMENT_ID, ORDER, status)));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "<html>Maintenance</html>", "{}" })
	void anUnreadableCardCheckIsRejected(String body) {
		cardCheckAnswer = body;

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_DATA"));
		assertThat(receivedBody).as("the authorization").isNull();
	}

	@Test
	void aCardCheckSignedWithAnotherKeyIsRejected() {
		cardCheckAnswer = signed(new RedsysSignature("somebody-else-key"), ORDER,
				CARD_CONFIGURATION.formatted(ORDER, "2.1.0", TRANS_ID));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_DATA"));
		assertThat(receivedBody).as("the authorization").isNull();
	}

	@Test
	void anErrorCodeInTheCardCheckIsRejectedWithIt() {
		cardCheckAnswer = """
				{"errorCode":"SIS0042","errorCodeDescription":"Error en el cálculo de la firma"}
				""";

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("SIS0042"));
		assertThat(receivedBody).as("the authorization").isNull();
	}

	/** Redsys's answer for a card without 3D Secure 2 (manual v2.1, 5.3.1). The gateway doesn't build version 1. */
	@ParameterizedTest
	@ValueSource(strings = { "NO_3DS_V2", "1.0.2", "" })
	void aCardWithout3DSecure2IsRejected(String protocolVersion) {
		cardCheckAnswer = signed(ORDER, CARD_CONFIGURATION.formatted(ORDER, protocolVersion, TRANS_ID));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_V2"));
		assertThat(receivedBody).as("the authorization").isNull();
	}

	@Test
	void aCardCheckWithoutTheAuthenticationIdIsRejected() {
		cardCheckAnswer = signed(ORDER, CARD_CONFIGURATION.formatted(ORDER, "2.2.0", ""));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_DATA"));
		assertThat(receivedBody).as("the authorization").isNull();
	}

	/**
	 * The manual calls the parameters "Base 64" and names Base64URL only elsewhere, so an answer may hold '+'
	 * and '/'. The URL decoder alone throws on them.
	 */
	@Test
	void answersInEitherBase64AlphabetAreRead() {
		String json = """
				{"Ds_Order":"%s","Ds_Response":"0000","Ds_MerchantData":"?????? >>>>>>"}
				""".formatted(ORDER);
		String standard = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
		assertThat(standard).as("the test's own premise").contains("+", "/");
		answer = jsonMapper.writeValueAsString(
				new RedsysMessage("HMAC_SHA512_V2", standard, signature.sign(ORDER, standard), null));

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Approved(ORDER));
	}

	@ParameterizedTest
	@ValueSource(strings = { "0000", "0099" })
	void aResponseFrom0To99IsApproved(String response) {
		answer = signedAnswer(ORDER, response);

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Approved(ORDER));
		verifyNoInteractions(systemLogWriter);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0101", "0190", "9997" })
	void anyOtherResponseIsDeclined(String response) {
		answer = signedAnswer(ORDER, response);

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Declined(response));
	}

	/** The real answer of the test shop to a payment without 3D Secure data (2026-12-16). */
	@Test
	void anErrorCodeIsRejected() {
		answer = """
				{"errorCode":"SIS0218","errorCodeDescription":"El comercio está configurado como seguro y la operación es No segura"}
				""";

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("SIS0218"));
		assertThat(savedLog()).isEqualTo(new SystemLogModel(LogLevel.WARN, LogReason.ACQUIRER_REJECTED, "RedsysAcquirer",
				"Redsys rejected payment=%s order=%s: SIS0218".formatted(PAYMENT_ID, ORDER)));
	}

	/** Redsys gives this error also when it approved the first request with that order. */
	@Test
	void aRepeatedOrderIsAnUnknownOutcome() {
		answer = """
				{"errorCode":"SIS0051","repeatOrderStatus":"S","errorCodeDescription":"Error número de pedido repetido"}
				""";
		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());

		answer = signedAnswer(ORDER, "0913");
		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
	}

	@Test
	void anApprovalSignedWithAnotherKeyIsNotTrusted() {
		answer = signedAnswer(new RedsysSignature("somebody-else-key"), ORDER, "0000");

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
	}

	@Test
	void theApprovalOfAnotherPaymentIsNotTrusted() {
		answer = signedAnswer(RedsysAcquirer.orderNumber(UUID.randomUUID()), "0000");

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
	}

	@Test
	void aTimeoutAfterSendingIsAnUnknownOutcome() {
		silent = true;

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(receivedBody).as("Redsys did receive the payment").isNotEmpty();
	}

	@Test
	void anHttpErrorIsAnUnknownOutcome() {
		httpStatus = 500;
		answer = "a body that could hold anything";

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(savedLog()).isEqualTo(new SystemLogModel(LogLevel.WARN, LogReason.ACQUIRER_UNKNOWN_OUTCOME, "RedsysAcquirer",
				"Unknown outcome at Redsys for payment=%s order=%s: HTTP 500".formatted(PAYMENT_ID, ORDER)));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "<html>Maintenance</html>", "{}" })
	void anUnreadableAnswerIsAnUnknownOutcome(String body) {
		answer = body;

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
	}

	/** Nothing reached Redsys, and the card check holds nothing anyway. */
	@Test
	void aClosedServerIsRejectedAtTheCardCheck() {
		redsys.stop(0);

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Rejected("NO_3DS_DATA"));
	}

	/** The authorization was sent, so Redsys may have held the money. */
	@Test
	void aConnectionLostDuringTheAuthorizationIsAnUnknownOutcome() {
		hangUp = true;

		assertThat(authorize()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(receivedBody).as("Redsys did receive the payment").isNotEmpty();
	}

	/** The capture is a confirmation: no card, the order of the preauthorization, the amount to take. */
	@Test
	void sendsASignedConfirmationWithoutCard() {
		answer = signedAnswer(ORDER, "0900");

		capture();

		JsonNode message = jsonMapper.readTree(receivedBody);
		String parameters = message.path("Ds_MerchantParameters").asString();
		assertThat(receivedPath).isEqualTo("/sis/rest/trataPeticionREST");
		assertThat(signature.isValid(ORDER, parameters, message.path("Ds_Signature").asString())).isTrue();
		assertThat(jsonMapper.readTree(Base64.getUrlDecoder().decode(parameters))).isEqualTo(jsonMapper.readTree("""
				{
					"DS_MERCHANT_MERCHANTCODE": "999008881",
					"DS_MERCHANT_TERMINAL": "1",
					"DS_MERCHANT_TRANSACTIONTYPE": "2",
					"DS_MERCHANT_ORDER": "%s",
					"DS_MERCHANT_AMOUNT": "10000",
					"DS_MERCHANT_CURRENCY": "978"
				}
				""".formatted(ORDER)));
	}

	/** What Redsys's test environment answered to a confirmation (2026-12-16, Postman folder 12). */
	@Test
	void aCaptureAnswered0900TookTheMoney() {
		answer = signedAnswer(ORDER, "0900");

		assertThat(capture()).isEqualTo(new AcquirerAnswer.Approved(ORDER));
		verifyNoInteractions(systemLogWriter);
	}

	/** Each operation has its own yes. Before the fix, every answer was read as a preauthorization's. */
	@Test
	void theYesOfOneOperationIsNotTheYesOfTheOther() {
		answer = signedAnswer(ORDER, "0000");
		assertThat(capture()).isEqualTo(new AcquirerAnswer.Declined("0000"));

		answer = signedAnswer(ORDER, "0900");
		assertThat(authorize()).isEqualTo(new AcquirerAnswer.Declined("0900"));
	}

	/** Redsys may have taken the money: this is not a no. */
	@Test
	void aCaptureTimeoutIsAnUnknownOutcome() {
		silent = true;

		assertThat(capture()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(receivedBody).as("Redsys did receive the capture").isNotEmpty();
	}

	/** The void is a cancellation: no card, the order of the preauthorization, the amount it held. */
	@Test
	void sendsASignedCancellationWithoutCard() {
		answer = signedAnswer(ORDER, "0400");

		cancel();

		JsonNode message = jsonMapper.readTree(receivedBody);
		String parameters = message.path("Ds_MerchantParameters").asString();
		assertThat(receivedPath).isEqualTo("/sis/rest/trataPeticionREST");
		assertThat(signature.isValid(ORDER, parameters, message.path("Ds_Signature").asString())).isTrue();
		assertThat(jsonMapper.readTree(Base64.getUrlDecoder().decode(parameters))).isEqualTo(jsonMapper.readTree("""
				{
					"DS_MERCHANT_MERCHANTCODE": "999008881",
					"DS_MERCHANT_TERMINAL": "1",
					"DS_MERCHANT_TRANSACTIONTYPE": "9",
					"DS_MERCHANT_ORDER": "%s",
					"DS_MERCHANT_AMOUNT": "10000",
					"DS_MERCHANT_CURRENCY": "978"
				}
				""".formatted(ORDER)));
	}

	/** What Redsys's test environment answered to the cancellation of an approved preauthorization (2026-12-16). */
	@Test
	void aCancellationAnswered0400ReleasedTheHold() {
		answer = signedAnswer(ORDER, "0400");

		assertThat(cancel()).isEqualTo(new AcquirerAnswer.Approved(ORDER));
		verifyNoInteractions(systemLogWriter);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0000", "0900" })
	void theYesOfAnotherOperationDoesNotCancel(String response) {
		answer = signedAnswer(ORDER, response);

		assertThat(cancel()).isEqualTo(new AcquirerAnswer.Declined(response));
	}

	/** Redsys may have released the hold: this is not a no. */
	@Test
	void aCancellationTimeoutIsAnUnknownOutcome() {
		silent = true;

		assertThat(cancel()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(receivedBody).as("Redsys did receive the cancellation").isNotEmpty();
	}

	/** The refund is a return (type 3): no card, the order of the preauthorization, the amount to give back. */
	@Test
	void sendsASignedRefundWithoutCard() {
		answer = signedAnswer(ORDER, "0900");

		refund();

		JsonNode message = jsonMapper.readTree(receivedBody);
		String parameters = message.path("Ds_MerchantParameters").asString();
		assertThat(receivedPath).isEqualTo("/sis/rest/trataPeticionREST");
		assertThat(signature.isValid(ORDER, parameters, message.path("Ds_Signature").asString())).isTrue();
		assertThat(jsonMapper.readTree(Base64.getUrlDecoder().decode(parameters))).isEqualTo(jsonMapper.readTree("""
				{
					"DS_MERCHANT_MERCHANTCODE": "999008881",
					"DS_MERCHANT_TERMINAL": "1",
					"DS_MERCHANT_TRANSACTIONTYPE": "3",
					"DS_MERCHANT_ORDER": "%s",
					"DS_MERCHANT_AMOUNT": "10000",
					"DS_MERCHANT_CURRENCY": "978"
				}
				""".formatted(ORDER)));
	}

	/** What Redsys's test environment answered to a refund (2026-12-16, Postman folder 12). */
	@Test
	void aRefundAnswered0900ReturnedTheMoney() {
		answer = signedAnswer(ORDER, "0900");

		assertThat(refund()).isEqualTo(new AcquirerAnswer.Approved(ORDER));
		verifyNoInteractions(systemLogWriter);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0000", "0400" })
	void theYesOfAnotherOperationDoesNotRefund(String response) {
		answer = signedAnswer(ORDER, response);

		assertThat(refund()).isEqualTo(new AcquirerAnswer.Declined(response));
	}

	/** Redsys may have returned the money: this is not a no. */
	@Test
	void aRefundTimeoutIsAnUnknownOutcome() {
		silent = true;

		assertThat(refund()).isEqualTo(new AcquirerAnswer.NoAnswer());
		assertThat(receivedBody).as("Redsys did receive the refund").isNotEmpty();
	}

	/** Redsys takes 12 letters and digits, and recommends that the first 4 are digits. */
	@Test
	void theOrderFitsRedsysAndIsAlwaysTheSameForAPayment() {
		assertThat(ORDER).matches("[0-9]{4}[0-9A-Za-z]{8}");
		assertThat(RedsysAcquirer.orderNumber(PAYMENT_ID)).isEqualTo(ORDER);
		assertThat(RedsysAcquirer.orderNumber(UUID.randomUUID())).isNotEqualTo(ORDER);
	}

	/** Spring logs the body at DEBUG, and Base64 hides nothing. */
	@Test
	void theMessageNeverPrintsItsParameters() {
		assertThat(new RedsysMessage("HMAC_SHA512_V2", "cGFyYW1ldGVycw", "c2lnbmF0dXJl", null).toString())
				.doesNotContain("cGFyYW1ldGVycw", "c2lnbmF0dXJl");
	}

	private SystemLogModel savedLog() {
		ArgumentCaptor<SystemLogModel> saved = ArgumentCaptor.forClass(SystemLogModel.class);
		verify(systemLogWriter).write(saved.capture());
		return saved.getValue();
	}

	private AcquirerAnswer authorize() {
		return authorize(10000, "EUR");
	}

	private AcquirerAnswer authorize(long amount, String currency) {
		return acquirer.authorize(new AuthorizationRequest(PAYMENT_ID, amount, currency, CARD, 3, 2049, "012", BROWSER, NOTIFICATION_URL));
	}

	private AcquirerAnswer afterChallenge() {
		return acquirer.authorizeAfterChallenge(
				new ChallengeCompletion(PAYMENT_ID, 10000, "EUR", CARD, 3, 2049, "012", "the-cres", "2.1.0"));
	}

	private AcquirerAnswer capture() {
		return acquirer.capture(new CaptureRequest(PAYMENT_ID, ORDER, 10000, "EUR"));
	}

	private AcquirerAnswer cancel() {
		return acquirer.cancel(new CancelRequest(PAYMENT_ID, ORDER, 10000, "EUR"));
	}

	private AcquirerAnswer refund() {
		return acquirer.refund(new RefundRequest(PAYMENT_ID, ORDER, 10000, "EUR"));
	}

	private String signedAnswer(String order, String response) {
		return signedAnswer(signature, order, response);
	}

	private String signedAnswer(RedsysSignature signature, String order, String response) {
		return signed(signature, order, """
				{"Ds_Order":"%s","Ds_Response":"%s","Ds_AuthorisationCode":"302850","Ds_TransactionType":"1"}
				""".formatted(order, response));
	}

	private String signed(String order, String json) {
		return signed(signature, order, json);
	}

	/** An answer as Redsys sends it: the parameters in Base64URL, signed with the order's key. */
	private String signed(RedsysSignature signature, String order, String json) {
		String parameters = Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
		return jsonMapper.writeValueAsString(
				new RedsysMessage("HMAC_SHA512_V2", parameters, signature.sign(order, parameters), null));
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

}
