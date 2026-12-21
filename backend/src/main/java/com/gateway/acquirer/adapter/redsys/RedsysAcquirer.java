package com.gateway.acquirer.adapter.redsys;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.acquirer.application.RefundRequest;
import com.gateway.acquirer.application.CaptureRequest;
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
import tools.jackson.databind.json.JsonMapper;

import java.math.BigInteger;
import java.util.Base64;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;


@Component
@ConditionalOnProperty(name = "app.acquirer.provider", havingValue = "redsys")
public class RedsysAcquirer implements Acquirer {

    private static final String REPEATED_ORDER_ERROR = "SIS0051";
    private static final int REPEATED_ORDER_RESPONSE = 913;

    private static final int ORDER_LENGTH = 12;
    private static final String ORDER_CHARACTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    //Endpoint from Redsys to target
    private static final String API_POST_REQUEST = "/trataPeticionREST";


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

    @Override
    public AcquirerAnswer authorize(AuthorizationRequest request) {
        String order = orderNumber(request.paymentId());

        return call(request.paymentId(), order, RedsysOperation.PREAUTHORIZATION, buildPostBody(request, order));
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
            answer = send(order, parameters);
        } catch (RestClientResponseException e) {

            // An HTTP error. Save only its status: the exception's message holds the response body
            return noAnswer(paymentId, order, "HTTP " + e.getStatusCode().value());

        } catch (RestClientException e) {

            // A timeout or a lost connection: Redsys may have done what we asked
            return noAnswer(paymentId, order, e.getMostSpecificCause().toString());

        }

        return readAnswer(paymentId, order, operation, answer);
    }

    private @NonNull Map<String, Object> buildPostBody(AuthorizationRequest request, String order) {
        Map<String, Object> parameters = commonParameters(RedsysOperation.PREAUTHORIZATION, order, request.amount(), request.currency());
        parameters.put("DS_MERCHANT_PAN", request.cardNumber());
        parameters.put("DS_MERCHANT_EXPIRYDATE", "%02d%02d".formatted(request.expiryYear() % 100, request.expiryMonth()));
        parameters.put("DS_MERCHANT_CVV2", request.cvc());

        return parameters;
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

    private String send(String order, Map<String, Object> parameters) {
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
                        url + RedsysAcquirer.API_POST_REQUEST,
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

            if (answer.merchantParameters() == null || answer.signature() == null
                    || !signature.isValid(order, answer.merchantParameters(), answer.signature())) {
                return noAnswer(paymentId, order, "the signature isn't valid");
            }

            String response = jsonMapper.readTree(Base64.getUrlDecoder().decode(answer.merchantParameters()))
                    .path("Ds_Response")
                    .asString("");

            return readResponse(paymentId, order, operation, response);

        } catch (JacksonException e) {
            return noAnswer(paymentId, order, "the body isn't JSON"); // don't save the body: we don't know what is in it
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
