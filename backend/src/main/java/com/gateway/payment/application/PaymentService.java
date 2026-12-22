package com.gateway.payment.application;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.config.i18n.MessageResolver;
import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.exception.BadRequestException;
import com.gateway.exception.ConflictException;
import com.gateway.exception.UnprocessableContentException;
import com.gateway.payment.adapter.db.PaymentOrderRepository;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.response.*;
import com.gateway.payment.domain.*;
import com.gateway.util.CardValidationUtil;
import com.gateway.util.HashUtil;
import com.gateway.vault.application.CardData;
import com.gateway.vault.application.CardVaultService;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private final MessageResolver messageResolver;
    private final PaymentOrderRepository paymentOrderRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Acquirer acquirer;
    private final CardVaultService cardVaultService;

    public PaymentService(MessageResolver messageResolver,
                          PaymentOrderRepository paymentOrderRepository,
                          TransactionTemplate transactionTemplate,
                          Clock clock,
                          Acquirer acquirer,
                          CardVaultService cardVaultService) {
        this.messageResolver = messageResolver;
        this.paymentOrderRepository = paymentOrderRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.acquirer = acquirer;
        this.cardVaultService = cardVaultService;
    }

    public PaymentOrderResponse createPaymentOrder(UUID merchantId,
                                                   long amount,
                                                   String currency,
                                                   String idempotencyKey) {

        validateCreatePayment(amount, currency, idempotencyKey);

        String requestHash = HashUtil.requestHash("create", amount, currency);

        PaymentOrderModel newPayment = transactionTemplate.execute(_ -> {

            // If another request is using the same key right now, this INSERT waits until that one ends
            if (idempotencyKeyUsed(merchantId, idempotencyKey, requestHash)){
                return null;
            }


            // key is new
            PaymentOrderModel payment = paymentOrderRepository.savePaymentOrder(merchantId, amount, currency, PaymentOrderStatus.CREATED);
            paymentOrderRepository.savePaymentEvent(payment.id(), payment.status());
            paymentOrderRepository.savePaymentOfKey(merchantId, idempotencyKey, payment.id());
            return payment;
        });

        if(newPayment != null){
            return PaymentOrderResponse.from(newPayment);
        }

        IdempotencyKey usedKey = paymentOrderRepository.findIdempotencyKey(merchantId, idempotencyKey);
        if(!usedKey.requestHash().equals(requestHash)){
            throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
        }

        return PaymentOrderResponse.from(paymentOrderRepository.findPaymentOrder(merchantId, usedKey.paymentId()));
    }

    private void validateCreatePayment(long amount, String currency, String idempotencyKey) {
        if(amount <= 0 || !PaymentCurrency.validCurrency(currency)){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.payment.creation.data"));
        }
        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }
    }


    public AuthorizeResponse authorizePayment(AuthenticatedMerchant merchant,
                                              String idempotencyKey,
                                              UUID paymentId,
                                              AuthorizeRequest request) {

        validateAuthorization(request, idempotencyKey);

        String requestHash = HashUtil.requestHash("authorize", paymentId);

        PaymentOrderModel payment = transactionTemplate.execute(_ ->{

            if (idempotencyKeyUsed(merchant.id(), idempotencyKey, requestHash)){
                return null; // key already used: it is a retry
            }

            Optional<PaymentOrderModel> updated = paymentOrderRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.CREATED,
                    PaymentOrderStatus.AUTHORIZING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentOrderRepository.savePaymentEvent(paymentId, PaymentOrderStatus.AUTHORIZING);
            paymentOrderRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

            return updated.orElse(null);
        });

        if(payment == null){
            return AuthorizeResponse.from(
                    paymentOfRetry(
                            merchant.id(),
                            idempotencyKey,
                            requestHash,
                            PaymentOrderStatus.AUTHORIZING
                    )
            );
        }


        AuthorizeRequest.Browser browser = request.browser(); // validateAuthorization refused a null one

        AcquirerAnswer answer = acquirer.authorize(new AuthorizationRequest(
                paymentId,
                payment.amount(),
                payment.currency(),
                request.cardNumber(),
                request.expiryMonth(),
                request.expiryYear(),
                request.cvc(),

                new AuthorizationRequest.Browser(
                        browser.acceptHeader(),
                        browser.userAgent(),
                        browser.language(),
                        browser.javaEnabled(),
                        browser.javascriptEnabled(),
                        browser.colorDepth(),
                        browser.screenHeight(),
                        browser.screenWidth(),
                        browser.timeZoneOffset()
                )
        ));


        PaymentOrderModel result = switch(answer) {
            case AcquirerAnswer.Approved(String acquirerReference) ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZING, PaymentOrderStatus.AUTHORIZED, acquirerReference);

            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZING, PaymentOrderStatus.FAILED, null);


            case AcquirerAnswer.ChallengeRequired _ ->
                    saveChallenge(merchant.id(), paymentId, request);

            case AcquirerAnswer.NoAnswer _ -> payment;
        };

        return AuthorizeResponse.from(result);
    }

    public CaptureResponse capturePayment(AuthenticatedMerchant merchant, UUID paymentId, String idempotencyKey) {

        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }

        String requestHash = HashUtil.requestHash("capture", paymentId);

        PaymentOrderModel payment = transactionTemplate.execute(_ -> {

            if (idempotencyKeyUsed(merchant.id(), idempotencyKey, requestHash)) return null;

            Optional<PaymentOrderModel> updated = paymentOrderRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.AUTHORIZED,
                    PaymentOrderStatus.CAPTURING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentOrderRepository.savePaymentEvent(paymentId, PaymentOrderStatus.CAPTURING);
            paymentOrderRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

            return updated.orElse(null);
        });

        if(payment == null){
            return CaptureResponse.from(
                    paymentOfRetry(
                            merchant.id(),
                            idempotencyKey,
                            requestHash,
                            PaymentOrderStatus.CAPTURING
                    )
            );
        }

        // No transaction is open here: the bank can take seconds
        AcquirerAnswer answer = acquirer.capture(new CaptureRequest(
                paymentId,
                payment.acquirerReference(),
                payment.amount(),
                payment.currency()
        ));

        PaymentOrderModel result = switch(answer) {
            // No reference to save: the payment keeps its authorization's, which void and refund send to the bank
            case AcquirerAnswer.Approved _ ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.CAPTURING, PaymentOrderStatus.CAPTURED, null);

            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.CAPTURING, PaymentOrderStatus.FAILED, null);

            // The bank may have taken the money: save nothing, so the payment stays CAPTURING
            case AcquirerAnswer.NoAnswer _ -> payment;

            // Only an authorization can ask for a challenge. Like NoAnswer, this saves nothing
            case AcquirerAnswer.ChallengeRequired _ -> throw new IllegalStateException("a capture got a 3D Secure challenge");
        };

        return CaptureResponse.from(result);
    }

    private void checkUpdatedPaymentOrFail(AuthenticatedMerchant merchant,
                                           UUID paymentId,
                                           Optional<PaymentOrderModel> updated) {
        if(updated.isEmpty()){
            paymentOrderRepository.findPaymentOrder(merchant.id(), paymentId); // throws a 404 if it doesn't exist
            throw new ConflictException(messageResolver.getMessage("error.payment.status.invalid"));
        }
    }

    public VoidResponse voidPayment(AuthenticatedMerchant merchant, UUID paymentId, String idempotencyKey) {

        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }

        String requestHash = HashUtil.requestHash("void", paymentId);

        PaymentOrderModel payment = transactionTemplate.execute(_ -> {

            if (idempotencyKeyUsed(merchant.id(), idempotencyKey, requestHash)) return null;

            Optional<PaymentOrderModel> updated = paymentOrderRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.AUTHORIZED,
                    PaymentOrderStatus.VOIDING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentOrderRepository.savePaymentEvent(paymentId, PaymentOrderStatus.VOIDING);
            paymentOrderRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

            return updated.orElse(null);
        });

        if(payment == null){
            return VoidResponse.from(
                    paymentOfRetry(
                            merchant.id(),
                            idempotencyKey,
                            requestHash,
                            PaymentOrderStatus.VOIDING
                    )
            );
        }


        AcquirerAnswer answer = acquirer.cancel(new CancelRequest(
                paymentId,
                payment.acquirerReference(),
                payment.amount(),
                payment.currency()
        ));

        PaymentOrderModel result = switch(answer) {
            case AcquirerAnswer.Approved _ ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.VOIDING, PaymentOrderStatus.VOIDED, null);

            // The bank refused to cancel, so the hold is still there: the shop can capture it or void it again
            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.VOIDING, PaymentOrderStatus.AUTHORIZED, null);

            // The hold may already be gone: save nothing, so the payment stays VOIDING
            case AcquirerAnswer.NoAnswer _ -> payment;

            // Only an authorization can ask for a challenge. Like NoAnswer, this saves nothing
            case AcquirerAnswer.ChallengeRequired _ -> throw new IllegalStateException("a void got a 3D Secure challenge");
        };

        return VoidResponse.from(result);
    }



    public RefundResponse refundPayment(AuthenticatedMerchant merchant,
                                        UUID paymentId,
                                        String idempotencyKey,
                                        long amount) {

        validateRefund(amount, idempotencyKey);

        String requestHash = HashUtil.requestHash("refund", paymentId, amount);

        StartedRefund started = transactionTemplate.execute(_ ->{

            if(idempotencyKeyUsed(merchant.id(), idempotencyKey, requestHash)) return null;

            Optional<PaymentOrderModel> updated = paymentOrderRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.CAPTURED,
                    PaymentOrderStatus.REFUNDING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);
            PaymentOrderModel payment = updated.orElseThrow();

            if(amount > payment.amount()){
                throw new BadRequestException(messageResolver.getMessage("error.invalid.refund.amount"));
            }

            paymentOrderRepository.savePaymentEvent(paymentId, PaymentOrderStatus.REFUNDING);
            paymentOrderRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);
            UUID refundId = paymentOrderRepository.saveRefund(paymentId, amount, RefundStatus.REFUNDING);

            return new StartedRefund(payment, refundId);
        });

        if(started == null){

            return RefundResponse.from(
                    paymentOfRetry(
                            merchant.id(),
                            idempotencyKey,
                            requestHash,
                            PaymentOrderStatus.REFUNDING
                    )
            );
        }

        AcquirerAnswer answer = acquirer.refund(
                new com.gateway.acquirer.application.RefundRequest(
                        paymentId,
                        started.payment().acquirerReference(),
                        amount,
                        started.payment().currency()
                )
        );


        PaymentOrderModel result = switch(answer) {
            case AcquirerAnswer.Approved _ ->
                    saveRefundResult(merchant.id(), paymentId, started.refundId(),
                            PaymentOrderStatus.REFUNDED, RefundStatus.REFUNDED);

            // The bank kept the money where it was: the payment is CAPTURED again, so the shop can try a new
            // refund with a new key.
            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ ->
                    saveRefundResult(merchant.id(), paymentId, started.refundId(),
                            PaymentOrderStatus.CAPTURED, RefundStatus.FAILED);

            // The money may be back on the card: the payment and its refund both stay REFUNDING
            case AcquirerAnswer.NoAnswer _ -> started.payment();

            // Only an authorization can ask for a challenge. Like NoAnswer, this saves nothing
            case AcquirerAnswer.ChallengeRequired _ -> throw new IllegalStateException("a refund got a 3D Secure challenge");
        };

        return RefundResponse.from(result);
    }


    private void validateRefund(long amount, String idempotencyKey) {
        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }

        if(amount <= 0){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.refund.amount"));
        }
    }


    private PaymentOrderModel saveResult(UUID merchantId,
                                         UUID paymentId,
                                         PaymentOrderStatus waiting,
                                         PaymentOrderStatus result,
                                         @Nullable String acquirerReference) {

        return transactionTemplate.execute(_ -> moveWithEvent(merchantId, paymentId, waiting, result, acquirerReference));
    }

    /**
     * One transaction for the status, its event, the card and the token: a crash can't leave REQUIRED_ACTION
     * without its card, nor a card that no payment points to. The vault joins this transaction.
     */
    private PaymentOrderModel saveChallenge(UUID merchantId, UUID paymentId, AuthorizeRequest request) {
        return transactionTemplate.execute(_ -> {

            PaymentOrderModel updated = moveWithEvent(
                    merchantId,
                    paymentId,
                    PaymentOrderStatus.AUTHORIZING,
                    PaymentOrderStatus.REQUIRED_ACTION,
                    null
            );

            UUID cardToken = cardVaultService.save(new CardData(
                    request.cardNumber(),
                    request.expiryMonth(),
                    request.expiryYear(),
                    request.cvc()
            ));

            if(!paymentOrderRepository.saveCardToken(merchantId, paymentId, cardToken)){
                throw new IllegalStateException("Payment %s disappeared while saving its card".formatted(paymentId));
            }

            return updated;
        });
    }

    private PaymentOrderModel saveRefundResult(UUID merchantId,
                                               UUID paymentId,
                                               UUID refundId,
                                               PaymentOrderStatus paymentResult,
                                               RefundStatus refundResult) {

        return transactionTemplate.execute(_ -> {
            PaymentOrderModel updated = moveWithEvent(merchantId, paymentId, PaymentOrderStatus.REFUNDING, paymentResult, null);

            if(!paymentOrderRepository.moveRefundStatus(refundId, RefundStatus.REFUNDING, refundResult)){
                throw new IllegalStateException("Refund %s is no longer %s".formatted(refundId, RefundStatus.REFUNDING));
            }

            return updated;
        });
    }

    /** Moves the payment out of the status it waited in and adds its event. Call it inside a transaction. */
    private PaymentOrderModel moveWithEvent(UUID merchantId,
                                            UUID paymentId,
                                            PaymentOrderStatus waiting,
                                            PaymentOrderStatus result,
                                            @Nullable String acquirerReference) {

        PaymentOrderModel updated = paymentOrderRepository.moveStatus(
                merchantId,
                paymentId,
                waiting,
                result,
                acquirerReference
        ).orElseThrow(() -> new IllegalStateException("Payment %s is no longer %s".formatted(paymentId, waiting)));

        paymentOrderRepository.savePaymentEvent(paymentId, result);

        return updated;
    }

    /**
     * A retry of a request whose key was already used: answer with what the first one did, without
     * calling the bank again. A key used for another request gets a 422, and a payment still waiting
     * for the bank's answer a 409: the first request hasn't finished, or its outcome is unknown.
     */
    private PaymentOrderModel paymentOfRetry(UUID merchantId,
                                             String idempotencyKey,
                                             String requestHash,
                                             PaymentOrderStatus status) {

        IdempotencyKey usedKey = paymentOrderRepository.findIdempotencyKey(merchantId, idempotencyKey);
        if(!usedKey.requestHash().equals(requestHash)){
            throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
        }

        PaymentOrderModel currentPayment = paymentOrderRepository.findPaymentOrder(merchantId, usedKey.paymentId());
        if(currentPayment.status() == status){
            throw new ConflictException(messageResolver.getMessage(stillWaitingMessage(status)));
        }

        return currentPayment;
    }


    private static String stillWaitingMessage(PaymentOrderStatus waiting) {
        return switch (waiting) {
            case AUTHORIZING -> "error.authorizing";
            case CAPTURING -> "error.capturing";
            case VOIDING -> "error.voiding";
            case REFUNDING -> "error.refunding";
            default ->
                    throw new IllegalArgumentException(waiting + " doesn't wait for the bank");
        };
    }

    private boolean idempotencyKeyUsed(UUID merchant, String idempotencyKey, String requestHash) {
        int count = paymentOrderRepository.saveIdempotencyKey(merchant, idempotencyKey, requestHash);

        return count == 0; // If no rows key is already used
    }

    private void validateAuthorization(AuthorizeRequest request, String idempotencyKey) {
        if(!CardValidationUtil.isValidCardNumber(request.cardNumber())) {
            throw new BadRequestException(messageResolver.getMessage("error.invalid.card"));
        }

        if(!CardValidationUtil.isValidExpiryMonth(request.expiryMonth())){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.expiry.month"));
        }

        if(!CardValidationUtil.isValidExpiryDate(request.expiryMonth(), request.expiryYear(), clock)){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.expiry.date"));
        }

        if(!CardValidationUtil.isValidCVC(request.cvc())){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.cvc"));
        }

        // Here, before AUTHORIZING is saved: a null found after it would end in a 500 and leave the payment stuck
        AuthorizeRequest.Browser browser = request.browser();
        if(browser == null || isBlank(browser.acceptHeader()) || isBlank(browser.userAgent()) || isBlank(browser.language())){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.browser"));
        }

        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }
    }

    private static boolean isBlank(@Nullable String text) {
        return text == null || text.isBlank();
    }


    /**
     * The API takes whole minor units (1999 for 19.99 EUR). Read into a long, Jackson turns 19.99 into 19
     * without an error, so the body arrives as a BigDecimal and is converted here, once. A missing amount,
     * a fraction or one past a long is a 400 that saves nothing; from here on every amount is a long, becase
     * we are sure that amount is correctly checked.
     */
    public long minorUnits(@Nullable BigDecimal amount) {
        if (amount == null) {
            throw new BadRequestException(messageResolver.getMessage("error.invalid.amount"));
        }

        try {
            return amount.longValueExact();
        } catch (ArithmeticException fractionOrOverflow) {
            throw new BadRequestException(messageResolver.getMessage("error.invalid.amount"));
        }
    }
}
