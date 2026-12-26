package com.gateway.acquirer.adapter.redsys;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.acquirer.application.RefundRequest;
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.acquirer.application.ChallengeCompletion;
import com.gateway.http.ExternalApiService;
import com.gateway.logging.LogReason;
import com.gateway.logging.SystemLogService;
import com.gateway.util.HashUtil;
import com.gateway.util.StringUtil;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Base64;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;


@Component
@ConditionalOnProperty(name = "app.acquirer.provider", havingValue = "redsys")
public class RedsysAcquirer implements Acquirer {

    private static final String REPEATED_ORDER_ERROR = "SIS0051";
    private static final int REPEATED_ORDER_RESPONSE = 913;

    private static final int ORDER_LENGTH = 12;
    private static final String ORDER_CHARACTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    // Redsys's REST endpoints, after app.acquirer.redsys.url (manual v2.1, 5.2.1 and 5.2.3)
    private static final String INIT_ENDPOINT = "/iniciaPeticionREST";
    // Every operation: the authorization with 3D Secure, and later the one after a challenge (5.2.5), capture, void, refund
    private static final String AUTHENTICATES_ENDPOINT = "/trataPeticionREST";

    private static final String CHALLENGE_REQUEST = "ChallengeRequest";

    // Our own codes for Rejected, when Redsys gives none. Saved in system_log, never shown to the shop
    private static final String NO_3DS_DATA = "NO_3DS_DATA";
    private static final String NO_3DS_V2 = "NO_3DS_V2"; // Redsys's own word for a card without 3D Secure 2
    private static final String INVALID_CHALLENGE = "INVALID_CHALLENGE";

    private final ExternalApiService externalApiService;
    private final SystemLogService systemLogService;
    private final JsonMapper jsonMapper;
    private final String url;
    private final String merchantCode;
    private final String terminal;
    private final RedsysSignature signature;

    public RedsysAcquirer(ExternalApiService externalApiService,
                          SystemLogService systemLogService,
                          JsonMapper jsonMapper,
                          @Value("${app.acquirer.redsys.url}") String url,
                          @Value("${app.acquirer.redsys.merchant-code}") String merchantCode,
                          @Value("${app.acquirer.redsys.terminal}") String terminal,
                          @Value("${app.acquirer.redsys.secret-key}") String secretKey) {

        this.externalApiService = externalApiService;
        this.systemLogService = systemLogService;
        this.jsonMapper = jsonMapper;
        this.url = url;
        this.merchantCode = merchantCode;
        this.terminal = terminal;
        this.signature = new RedsysSignature(secretKey);
    }

    /**
     * Two calls with the same order (manual v2.1, 5.2.1 and 5.2.3). The first asks which 3D Secure the card
     * uses, and moves no money. The second authenticates and preauthorizes in one call: the issuer approves
     * it without the shopper (frictionless), declines it, or asks for a challenge. The payment service sees
     * one answer and never knows there were two calls.
     */
    @Override
    public AcquirerAnswer authorize(AuthorizationRequest request) {
        String order = orderNumber(request.paymentId());

        return switch (cardConfiguration(request, order)) {
            case CardConfiguration.Stopped(AcquirerAnswer.Rejected rejected) -> rejected;
            case CardConfiguration.ThreeDSecure card -> call(
                    request.paymentId(),
                    order,
                    RedsysOperation.PREAUTHORIZATION,
                    buildPostBody(request, order, card)
            );
        };
    }

    /**
     * The first call: which 3D Secure the card uses (manual v2.1, 5.2.1). It only reads the card's setup and
     * holds nothing, so a timeout here is not an unknown outcome: every failure is Rejected.
     */
    private CardConfiguration cardConfiguration(AuthorizationRequest request, String order) {
        UUID paymentId = request.paymentId();

        Map<String, Object> parameters = commonParameters(RedsysOperation.PREAUTHORIZATION, order, request.amount(), request.currency());
        parameters.put("DS_MERCHANT_PAN", request.cardNumber()); // no expiry date and no CVV: the manual's example sends only the number
        parameters.put("DS_MERCHANT_EMV3DS", Map.of("threeDSInfo", "CardData"));

        String body;
        try {
            body = send(INIT_ENDPOINT, order, parameters);
        } catch (RestClientResponseException e) {
            return stopped(paymentId, order, NO_3DS_DATA, "HTTP " + e.getStatusCode().value()); // never the body
        } catch (RestClientException e) {
            return stopped(paymentId, order, NO_3DS_DATA, e.getMostSpecificCause().toString());
        }

        if (body == null) {
            return stopped(paymentId, order, NO_3DS_DATA, "empty body");
        }

        try {
            RedsysMessage answer = jsonMapper.readValue(body, RedsysMessage.class);

            if (answer.errorCode() != null) {
                return stopped(paymentId, order, answer.errorCode(), answer.errorCode());
            }

            Optional<JsonNode> trusted = trustedParameters(order, answer);
            if (trusted.isEmpty()) {
                return stopped(paymentId, order, NO_3DS_DATA, "the signature isn't valid");
            }

            JsonNode emv3ds = trusted.get().path("Ds_EMV3DS");
            String protocolVersion = emv3ds.path("protocolVersion").asString("");
            String threeDSServerTransID = emv3ds.path("threeDSServerTransID").asString("");

            if (!protocolVersion.startsWith("2.")) {
                // NO_3DS_V2: the manual's answer is a 3D Secure 1 flow (5.3), which the gateway doesn't build
                return stopped(paymentId, order, NO_3DS_V2, "protocolVersion=" + protocolVersion);
            }
            if (threeDSServerTransID.isBlank()) {
                return stopped(paymentId, order, NO_3DS_DATA, "no threeDSServerTransID");
            }

            // The answer may hold a threeDSMethodURL too: the gateway doesn't run that browser step (threeDSCompInd N)
            return new CardConfiguration.ThreeDSecure(protocolVersion, threeDSServerTransID);

        } catch (JacksonException | IllegalArgumentException e) {
            return stopped(paymentId, order, NO_3DS_DATA, "the body isn't readable");
        }
    }

    private CardConfiguration.Stopped stopped(UUID paymentId, String order, String code, String cause) {
        systemLogService.warn(LogReason.ACQUIRER_REJECTED, RedsysAcquirer.class,
                "No 3D Secure data from Redsys for payment={} order={}: {}", paymentId, order, cause);

        return new CardConfiguration.Stopped(new AcquirerAnswer.Rejected(code));
    }

    /**
     * The authorization after the challenge: Redsys's "Segundo trataPeticion" (pagosonline.redsys.es,
     * "Realizar un pago" and "Preautorizaciones y Confirmaciones", read on 2026-12-22). The same order as the
     * first one, as the page requires, and the CRes the issuer's page gave the shopper's browser. Both pages'
     * examples send the card, its expiry and the CVV again; neither says whether each one is required.
     */
    @Override
    public AcquirerAnswer authorizeAfterChallenge(ChallengeCompletion request) {
        String order = orderNumber(request.paymentId());

        Map<String, Object> parameters = commonParameters(RedsysOperation.PREAUTHORIZATION, order, request.amount(), request.currency());
        parameters.put("DS_MERCHANT_PAN", request.cardNumber());
        parameters.put("DS_MERCHANT_EXPIRYDATE", expiryDate(request.expiryMonth(), request.expiryYear()));
        parameters.put("DS_MERCHANT_CVV2", request.cvc());

        Map<String, String> emv3ds = new LinkedHashMap<>();
        emv3ds.put("threeDSInfo", "ChallengeResponse");
        emv3ds.put("protocolVersion", request.messageVersion());
        emv3ds.put("cres", request.cres());
        parameters.put("DS_MERCHANT_EMV3DS", emv3ds);

        return call(request.paymentId(), order, RedsysOperation.PREAUTHORIZATION, parameters);
    }

    /**
     * A confirmation of the preauthorization: the same order and the amount to take. No card and no
     * 3D Secure, because Redsys finds the preauthorization by its order.
     */
    @Override
    public AcquirerAnswer capture(CaptureRequest request) {
        String order = request.acquirerReference(); // the preauthorization's order: Approved gave it

        Map<String, Object> parameters = commonParameters(
                RedsysOperation.CONFIRMATION,
                order,
                request.amount(),
                request.currency()
        );

        return call(request.paymentId(), order, RedsysOperation.CONFIRMATION, parameters);
    }

    /** A cancellation of the preauthorization: the same order and amount, no card, like the capture. */
    @Override
    public AcquirerAnswer cancel(CancelRequest request) {
        String order = request.acquirerReference(); // the preauthorization's order: Approved gave it

        Map<String, Object> parameters = commonParameters(
                RedsysOperation.CANCELLATION,
                order,
                request.amount(),
                request.currency()
        );

        return call(request.paymentId(), order, RedsysOperation.CANCELLATION, parameters);
    }

    @Override
    public AcquirerAnswer refund(RefundRequest request) {
        String order = request.acquirerReference();

        Map<String, Object> parameters = commonParameters(
                RedsysOperation.REFUND,
                order,
                request.amount(),
                request.currency()
        );

        return call(request.paymentId(), order, RedsysOperation.REFUND, parameters);
    }

    private AcquirerAnswer call(UUID paymentId, String order, RedsysOperation operation, Map<String, Object> parameters) {
        String answer;

        try {
            answer = send(AUTHENTICATES_ENDPOINT, order, parameters);
        } catch (RestClientResponseException e) {

            // An HTTP error. Save only its status: the exception's message holds the response body
            return noAnswer(paymentId, order, "HTTP " + e.getStatusCode().value());

        } catch (RestClientException e) {

            // A timeout or a lost connection: Redsys may have done what we asked
            return noAnswer(paymentId, order, e.getMostSpecificCause().toString());

        }

        return readAnswer(paymentId, order, operation, answer);
    }

    private @NonNull Map<String, Object> buildPostBody(AuthorizationRequest request,
                                                       String order,
                                                       CardConfiguration.ThreeDSecure card) {

        Map<String, Object> parameters = commonParameters(RedsysOperation.PREAUTHORIZATION, order, request.amount(), request.currency());
        parameters.put("DS_MERCHANT_PAN", request.cardNumber());
        parameters.put("DS_MERCHANT_EXPIRYDATE", expiryDate(request.expiryMonth(), request.expiryYear()));
        parameters.put("DS_MERCHANT_CVV2", request.cvc());
        parameters.put("DS_MERCHANT_EMV3DS", authenticationData(request, card));

        return parameters;
    }

    /**
     * The 3D Secure part of the authorization (manual v2.1, 5.2.3).
     *
     * <p>threeDSCompInd is N: the gateway doesn't run the 3DS Method, the issuer's hidden page that reads the
     * device. The manual says to send N when it doesn't run or doesn't finish within 10 seconds.
     */
    private Map<String, String> authenticationData(AuthorizationRequest request,
                                                   CardConfiguration.ThreeDSecure card) {

        AuthorizationRequest.Browser browser = request.browser();
        Map<String, String> emv3ds = new LinkedHashMap<>();
        emv3ds.put("threeDSInfo", "AuthenticationData");
        emv3ds.put("protocolVersion", card.protocolVersion());
        emv3ds.put("threeDSServerTransID", card.threeDSServerTransID());
        emv3ds.put("threeDSCompInd", "N");
        emv3ds.put("notificationURL", request.notificationUrl()); // where the issuer's page sends the browser after a challenge
        emv3ds.put("browserAcceptHeader", browser.acceptHeader());
        emv3ds.put("browserUserAgent", browser.userAgent());
        emv3ds.put("browserLanguage", browser.language());
        emv3ds.put("browserJavaEnabled", Boolean.toString(browser.javaEnabled()));
        emv3ds.put("browserJavascriptEnabled", Boolean.toString(browser.javascriptEnabled()));
        emv3ds.put("browserColorDepth", Integer.toString(browser.colorDepth()));
        emv3ds.put("browserScreenHeight", Integer.toString(browser.screenHeight()));
        emv3ds.put("browserScreenWidth", Integer.toString(browser.screenWidth()));
        emv3ds.put("browserTZ", Integer.toString(browser.timeZoneOffset()));

        return emv3ds;
    }

    /** YYMM, as Redsys wants it: December 2049 is 4912. */
    private static String expiryDate(int month, int year) {
        return "%02d%02d".formatted(year % 100, month);
    }

    /** What every operation sends: our shop, what to do, the order and the amount. */
    private Map<String, Object> commonParameters(RedsysOperation operation, String order, long amount, String currency) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("DS_MERCHANT_MERCHANTCODE", merchantCode);
        parameters.put("DS_MERCHANT_TERMINAL", terminal);
        parameters.put("DS_MERCHANT_TRANSACTIONTYPE", operation.transactionType);
        parameters.put("DS_MERCHANT_ORDER", order);
        parameters.put("DS_MERCHANT_AMOUNT", Long.toString(amount)); // minor units, like ours
        parameters.put("DS_MERCHANT_CURRENCY", Currency.getInstance(currency).getNumericCodeAsString());

        return parameters;
    }

    private String send(String endpoint, String order, Map<String, Object> parameters) {
        String merchantParameters = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(jsonMapper.writeValueAsBytes(parameters));

        RedsysMessage message = new RedsysMessage(
                RedsysSignature.VERSION,
                merchantParameters,
                signature.sign(order, merchantParameters),
                null
        );

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        // Read it as text: Redsys answers JSON but labels it text/plain, so Spring wouldn't map it to a class
        return externalApiService.exchange(
                        url + endpoint,
                        HttpMethod.POST,
                        new HttpEntity<>(message, headers),
                        String.class
        ).getBody();
    }

    private AcquirerAnswer readAnswer(UUID paymentId, String order, RedsysOperation operation, String body) {
        if (body == null) {
            return noAnswer(paymentId, order, "empty body");
        }

        try {
            RedsysMessage answer = jsonMapper.readValue(body, RedsysMessage.class);

            if (answer.errorCode() != null) {
                return readError(paymentId, order, answer.errorCode());
            }

            Optional<JsonNode> trusted = trustedParameters(order, answer);
            if (trusted.isEmpty()) {
                return noAnswer(paymentId, order, "the signature isn't valid");
            }

            JsonNode emv3ds = trusted.get().path("Ds_EMV3DS");
            if (operation == RedsysOperation.PREAUTHORIZATION
                    && CHALLENGE_REQUEST.equals(emv3ds.path("threeDSInfo").asString(""))) {
                return readChallenge(paymentId, order, emv3ds); // it has no Ds_Response
            }

            return readResponse(paymentId, order, operation, trusted.get().path("Ds_Response").asString(""));

        } catch (JacksonException | IllegalArgumentException e) {
            return noAnswer(paymentId, order, "the body isn't readable"); // don't save the body: we don't know what is in it
        }
    }

    /**
     * The answer's parameters, only when Redsys signed them for this order. The manual calls them "Base 64"
     * and names Base64URL only elsewhere, so both alphabets are read. A broken one throws
     * IllegalArgumentException, which the callers treat as an unreadable answer.
     */
    private Optional<JsonNode> trustedParameters(String order, RedsysMessage answer) {
        if (answer.merchantParameters() == null || answer.signature() == null
                || !signature.isValid(order, answer.merchantParameters(), answer.signature())) {
            return Optional.empty();
        }

        String urlSafe = answer.merchantParameters().replace('+', '-').replace('/', '_');

        return Optional.of(jsonMapper.readTree(Base64.getUrlDecoder().decode(urlSafe)));
    }

    /**
     * The issuer wants the shopper on its page (manual v2.1, 5.2.3). Nothing is held yet. Redsys signed this
     * answer, so one without the page, the CReq or the version is Rejected, not an unknown outcome. The page
     * must be an http or https URL: the shopper's browser posts to it from our page.
     */
    private AcquirerAnswer readChallenge(UUID paymentId, String order, JsonNode emv3ds) {
        String acsUrl = emv3ds.path("acsURL").asString("");
        String creq = emv3ds.path("CReq").asString("");
        String protocolVersion = emv3ds.path("protocolVersion").asString("");

        if (!isWebUrl(acsUrl) || creq.isBlank() || protocolVersion.isBlank()) {
            systemLogService.warn(LogReason.ACQUIRER_REJECTED, RedsysAcquirer.class,
                    "Redsys asked for a challenge without a valid acsURL, CReq or protocolVersion: payment={} order={}",
                    paymentId, order);
            return new AcquirerAnswer.Rejected(INVALID_CHALLENGE);
        }

        return new AcquirerAnswer.ChallengeRequired(acsUrl, creq, protocolVersion);
    }

    private static boolean isWebUrl(String url) {
        try {
            URI uri = new URI(url);
            return uri.isAbsolute() && uri.getHost() != null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * Redsys stopped the request before it reached the issuer.
     * */
    private AcquirerAnswer readError(UUID paymentId, String order, String errorCode) {
        if (errorCode.equals(REPEATED_ORDER_ERROR)) {
            return noAnswer(paymentId, order, "Redsys already has this order"); // and it may have approved it
        }

        systemLogService.warn(LogReason.ACQUIRER_REJECTED, RedsysAcquirer.class,
                "Redsys rejected payment={} order={}: {}", paymentId, order, errorCode);

        return new AcquirerAnswer.Rejected(errorCode);
    }

    /**
     * The result of the operation: its own yes, anything else is a no with its reason.
     * <a href="https://canales.redsys.es/ayuda/documentacion/Manual%20integracion%20para%20conexion%20por%20Redireccion.pdf">...</a>
     * */
    private AcquirerAnswer readResponse(UUID paymentId, String order, RedsysOperation operation, String response) {
        if (!StringUtil.isNumeric(response)) {
            return noAnswer(paymentId, order, "no Ds_Response");
        }

        int code = Integer.parseInt(response);
        if (operation.isYes(code)) {
            return new AcquirerAnswer.Approved(order); // capture and void find the payment by its order
        }
        if (code == REPEATED_ORDER_RESPONSE) {
            return noAnswer(paymentId, order, "Redsys already has this order");
        }

        return new AcquirerAnswer.Declined(response);
    }

    private AcquirerAnswer noAnswer(UUID paymentId, String order, String cause) {
        systemLogService.warn(LogReason.ACQUIRER_UNKNOWN_OUTCOME, RedsysAcquirer.class,
                "Unknown outcome at Redsys for payment={} order={}: {}", paymentId, order, cause);

        return new AcquirerAnswer.NoAnswer();
    }

    /**
     * Redsys's id for the payment: 12 letters and digits, the first 4 digits only. Our UUID doesn't fit,
     * so this is calculated from it: the same payment always gives the same order. After a timeout we can
     * still name the payment, and Redsys refuses to process the same one twice.
     */
    static String orderNumber(UUID paymentId) {
        BigInteger rest = new BigInteger(HashUtil.sha256(paymentId.toString()), 16);

        StringBuilder order = new StringBuilder(ORDER_LENGTH);

        for (int i = 0; i < ORDER_LENGTH; i++) {

            int choices = i < 4 ? 10 : ORDER_CHARACTERS.length(); // the first 10 characters are the digits
            BigInteger[] division = rest.divideAndRemainder(BigInteger.valueOf(choices));
            order.append(ORDER_CHARACTERS.charAt(division[1].intValue()));
            rest = division[0];

        }
        return order.toString();
    }
}
