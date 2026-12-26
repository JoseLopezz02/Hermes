package com.gateway.payment.application;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.acquirer.application.ChallengeCompletion;
import com.gateway.config.i18n.MessageResolver;
import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.exception.BadRequestException;
import com.gateway.exception.ConflictException;
import com.gateway.exception.NotFoundException;
import com.gateway.exception.UnprocessableContentException;
import com.gateway.payment.adapter.db.PaymentRepository;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.response.*;
import com.gateway.payment.domain.*;
import com.gateway.util.CardValidationUtil;
import com.gateway.util.HashUtil;
import com.gateway.vault.application.CardData;
import com.gateway.vault.application.CardVaultService;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int CHALLENGE_TOKEN_BYTES = 32;
    private static final int MAX_RETURN_URL_LENGTH = 2048;

    private final MessageResolver messageResolver;
    private final PaymentRepository paymentRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Acquirer acquirer;
    private final CardVaultService cardVaultService;
    private final String notificationUrl;
    private final String challengeUrl;
    private final Duration challengeTtl;

    public PaymentService(MessageResolver messageResolver,
                          PaymentRepository paymentRepository,
                          TransactionTemplate transactionTemplate,
                          Clock clock,
                          Acquirer acquirer,
                          CardVaultService cardVaultService,
                          @Value("${app.three-ds.notification-url}") String notificationUrl,
                          @Value("${app.three-ds.challenge-url}") String challengeUrl,
                          @Value("${app.three-ds.challenge-ttl}") Duration challengeTtl) {
        this.messageResolver = messageResolver;
        this.paymentRepository = paymentRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.acquirer = acquirer;
        this.cardVaultService = cardVaultService;
        this.notificationUrl = notificationUrl;
        this.challengeUrl = challengeUrl;
        this.challengeTtl = challengeTtl;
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
            PaymentOrderModel payment = paymentRepository.savePaymentOrder(merchantId, amount, currency, PaymentOrderStatus.CREATED);
            paymentRepository.savePaymentEvent(payment.id(), payment.status());
            paymentRepository.savePaymentOfKey(merchantId, idempotencyKey, payment.id());
            return payment;
        });

        if(newPayment != null){
            return PaymentOrderResponse.from(newPayment);
        }

        IdempotencyKey usedKey = paymentRepository.findIdempotencyKey(merchantId, idempotencyKey);
        if(!usedKey.requestHash().equals(requestHash)){
            throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
        }

        return PaymentOrderResponse.from(paymentRepository.findPaymentOrder(merchantId, usedKey.paymentId()));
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

            Optional<PaymentOrderModel> updated = paymentRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.CREATED,
                    PaymentOrderStatus.AUTHORIZING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentRepository.savePaymentEvent(paymentId, PaymentOrderStatus.AUTHORIZING);
            paymentRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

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

        // It names this payment's challenge in the URLs, if the issuer asks for one. It must go to the bank now,
        // inside notificationURL, before anyone knows; it is saved, as its hash, only with a challenge.
        String challengeToken = newChallengeToken();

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
                ),
                notificationUrl + "/" + challengeToken
        ));


        return switch(answer) {
            case AcquirerAnswer.Approved(String acquirerReference) -> AuthorizeResponse.from(
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZING, PaymentOrderStatus.AUTHORIZED, acquirerReference));

            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ -> AuthorizeResponse.from(
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZING, PaymentOrderStatus.FAILED, null));

            case AcquirerAnswer.ChallengeRequired challenge -> AuthorizeResponse.withRedirect(
                    saveChallenge(merchant.id(), paymentId, request, challenge, challengeToken),
                    challengeUrl + "/" + challengeToken);

            case AcquirerAnswer.NoAnswer _ -> AuthorizeResponse.from(payment);
        };
    }

    public PaymentOrderResponse findPayment(UUID merchantId, UUID paymentId) {
        return PaymentOrderResponse.from(paymentRepository.findPaymentOrder(merchantId, paymentId));
    }

    /**
     * The shopper's browser opens the challenge's page on the gateway. While the challenge waits, the page
     * posts the CReq to the issuer's page; after it has ended, or once it has expired, the browser goes back
     * to the shop.
     */
    public ChallengePage challengePage(String challengeToken) {
        PaymentChallenge challenge = findChallenge(challengeToken);

        if (expired(challenge)) {
            expireChallenge(challenge);
            return new ChallengePage.BackToShop(backToShop(challenge));
        }

        if (challenge.status() != PaymentOrderStatus.REQUIRED_ACTION) {
            return new ChallengePage.BackToShop(backToShop(challenge));
        }

        return new ChallengePage.IssuerPage(challenge.acsUrl(), challenge.creq());
    }

    /**
     * The issuer's page sends the shopper's browser back with the challenge's result (the CRes). The gateway
     * doesn't read it: it sends it to the bank with the card, in the authorization after the challenge, and
     * saves what the bank answers. Whatever happens, the browser goes back to the shop, which reads the
     * payment's status with its API key: the browser's word is never the result.
     *
     * <p>The same recipe as authorize: move the payment out of REQUIRED_ACTION in one conditional update and
     * commit, call the bank with no transaction open, then save the answer. Only one return can win the
     * update, so a CRes posted twice, or two at once, calls the bank once.
     */
    public URI completeChallenge(String challengeToken, @Nullable String cres) {
        PaymentChallenge challenge = findChallenge(challengeToken);

        if (isBlank(cres)) {
            // Not a result: nothing moves, and the shopper can still come back with the real one
            throw new BadRequestException(messageResolver.getMessage("error.challenge.result.missing"));
        }

        if (expired(challenge)) {
            expireChallenge(challenge);
            return backToShop(challenge); // too late: the bank isn't called
        }

        if (challenge.status() != PaymentOrderStatus.REQUIRED_ACTION) {
            return backToShop(challenge); // already handled: the bank isn't called again
        }

        // Read before anything moves: a card that is gone ends the challenge as if it had expired
        Optional<CardData> card = cardVaultService.open(challenge.cardToken());
        if (card.isEmpty()) {
            expireChallenge(challenge);
            return backToShop(challenge);
        }

        boolean moved = Boolean.TRUE.equals(transactionTemplate.execute(_ -> {
            Optional<PaymentOrderModel> updated = paymentRepository.moveStatus(
                    challenge.merchantId(),
                    challenge.paymentId(),
                    PaymentOrderStatus.REQUIRED_ACTION,
                    PaymentOrderStatus.AUTHORIZING
            );
            updated.ifPresent(_ -> paymentRepository.savePaymentEvent(challenge.paymentId(), PaymentOrderStatus.AUTHORIZING));
            return updated.isPresent();
        }));

        if (!moved) {
            return backToShop(challenge); // another return won: it calls the bank, this one doesn't
        }

        CardData cardData = card.get();
        AcquirerAnswer answer = acquirer.authorizeAfterChallenge(new ChallengeCompletion(
                challenge.paymentId(),
                challenge.amount(),
                challenge.currency(),
                cardData.number(),
                cardData.expiryMonth(),
                cardData.expiryYear(),
                cardData.cvc(),
                cres,
                challenge.messageVersion()
        ));

        switch (answer) {
            case AcquirerAnswer.Approved(String acquirerReference) ->
                    endChallenge(challenge, PaymentOrderStatus.AUTHORIZED, acquirerReference);

            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ ->
                    endChallenge(challenge, PaymentOrderStatus.FAILED, null);

            // A second challenge has no way to reach the shopper, and nothing is held while one is asked: FAILED
            case AcquirerAnswer.ChallengeRequired _ ->
                    endChallenge(challenge, PaymentOrderStatus.FAILED, null);

            // The bank may have approved it: the payment stays AUTHORIZING, as after authorize's NoAnswer
            case AcquirerAnswer.NoAnswer _ -> endChallenge(challenge, null, null);
        }

        return backToShop(challenge);
    }

    private PaymentChallenge findChallenge(String challengeToken) {
        return paymentRepository.findChallenge(HashUtil.sha256(challengeToken))
                .orElseThrow(() -> new NotFoundException(messageResolver.getMessage("error.request.resource.notfound")));
    }

    private boolean expired(PaymentChallenge challenge) {
        return !clock.instant().isBefore(challenge.expiresAt());
    }

    /**
     * The shopper didn't come back in time: FAILED (José, 2026-12-22), and the card is forgotten. Nothing is
     * held while a challenge waits, so no bank call is needed. A conditional update: if another request
     * moved the payment first, this changes nothing, and that request forgets the card.
     */
    private void expireChallenge(PaymentChallenge challenge) {
        transactionTemplate.executeWithoutResult(_ -> paymentRepository.moveStatus(
                        challenge.merchantId(),
                        challenge.paymentId(),
                        PaymentOrderStatus.REQUIRED_ACTION,
                        PaymentOrderStatus.FAILED
                ).ifPresent(_ -> {
                    paymentRepository.savePaymentEvent(challenge.paymentId(), PaymentOrderStatus.FAILED);
                    forgetCard(challenge);
                })
        );
    }

    /**
     * Saves the bank's answer to the authorization after the challenge, and forgets the card in the same
     * transaction: the authorization has been sent, so the card and its CVV are never needed again. A null
     * result (NoAnswer) moves nothing, but still forgets the card: resolving it later needs only the order.
     */
    private void endChallenge(PaymentChallenge challenge,
                              @Nullable PaymentOrderStatus result,
                              @Nullable String acquirerReference) {
        transactionTemplate.executeWithoutResult(_ -> {
            if (result != null) {
                moveWithEvent(challenge.merchantId(), challenge.paymentId(), PaymentOrderStatus.AUTHORIZING, result, acquirerReference);
            }
            forgetCard(challenge);
        });
    }

    private void forgetCard(PaymentChallenge challenge) {
        if (challenge.cardToken() != null) {
            cardVaultService.delete(challenge.cardToken());
            paymentRepository.forgetCardToken(challenge.paymentId());
        }
    }

    private static URI backToShop(PaymentChallenge challenge) {
        return UriComponentsBuilder.fromUriString(challenge.returnUrl())
                .queryParam("paymentId", challenge.paymentId())
                .build()
                .toUri();
    }

    private static String newChallengeToken() {
        byte[] token = new byte[CHALLENGE_TOKEN_BYTES];
        SECURE_RANDOM.nextBytes(token);

        return Base64.getUrlEncoder().withoutPadding().encodeToString(token);
    }

    public CaptureResponse capturePayment(AuthenticatedMerchant merchant, UUID paymentId, String idempotencyKey) {

        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }

        String requestHash = HashUtil.requestHash("capture", paymentId);

        PaymentOrderModel payment = transactionTemplate.execute(_ -> {

            if (idempotencyKeyUsed(merchant.id(), idempotencyKey, requestHash)) return null;

            Optional<PaymentOrderModel> updated = paymentRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.AUTHORIZED,
                    PaymentOrderStatus.CAPTURING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentRepository.savePaymentEvent(paymentId, PaymentOrderStatus.CAPTURING);
            paymentRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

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
            paymentRepository.findPaymentOrder(merchant.id(), paymentId); // throws a 404 if it doesn't exist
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

            Optional<PaymentOrderModel> updated = paymentRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.AUTHORIZED,
                    PaymentOrderStatus.VOIDING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentRepository.savePaymentEvent(paymentId, PaymentOrderStatus.VOIDING);
            paymentRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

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

            Optional<PaymentOrderModel> updated = paymentRepository.moveStatus(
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

            paymentRepository.savePaymentEvent(paymentId, PaymentOrderStatus.REFUNDING);
            paymentRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);
            UUID refundId = paymentRepository.saveRefund(paymentId, amount, RefundStatus.REFUNDING);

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
     * One transaction for the status, its event, the card, its token and the challenge: a crash can't leave
     * REQUIRED_ACTION without its card or its challenge, nor a card that no payment points to. The vault
     * joins this transaction.
     */
    private PaymentOrderModel saveChallenge(UUID merchantId,
                                            UUID paymentId,
                                            AuthorizeRequest request,
                                            AcquirerAnswer.ChallengeRequired challenge,
                                            String challengeToken) {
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

            if(!paymentRepository.saveCardToken(merchantId, paymentId, cardToken)){
                throw new IllegalStateException("Payment %s disappeared while saving its card".formatted(paymentId));
            }

            Instant now = clock.instant();
            paymentRepository.saveChallenge(
                    paymentId,
                    HashUtil.sha256(challengeToken),
                    challenge.acsUrl(),
                    challenge.creq(),
                    challenge.messageVersion(),
                    request.returnUrl(),
                    now,
                    now.plus(challengeTtl)
            );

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

            if(!paymentRepository.moveRefundStatus(refundId, RefundStatus.REFUNDING, refundResult)){
                throw new IllegalStateException("Refund %s is no longer %s".formatted(refundId, RefundStatus.REFUNDING));
            }

            return updated;
        });
    }

    private PaymentOrderModel moveWithEvent(UUID merchantId,
                                            UUID paymentId,
                                            PaymentOrderStatus waiting,
                                            PaymentOrderStatus result,
                                            @Nullable String acquirerReference) {

        PaymentOrderModel updated = paymentRepository.moveStatus(
                merchantId,
                paymentId,
                waiting,
                result,
                acquirerReference
        ).orElseThrow(() -> new IllegalStateException("Payment %s is no longer %s".formatted(paymentId, waiting)));

        paymentRepository.savePaymentEvent(paymentId, result);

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

        IdempotencyKey usedKey = paymentRepository.findIdempotencyKey(merchantId, idempotencyKey);
        if(!usedKey.requestHash().equals(requestHash)){
            throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
        }

        PaymentOrderModel currentPayment = paymentRepository.findPaymentOrder(merchantId, usedKey.paymentId());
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
        int count = paymentRepository.saveIdempotencyKey(merchant, idempotencyKey, requestHash);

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

        if(!isWebUrl(request.returnUrl())){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.return.url"));
        }

        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }
    }

    private static boolean isBlank(@Nullable String text) {
        return text == null || text.isBlank();
    }

    /** An absolute http or https URL with a host, at most 2048 characters: where a browser can be sent. */
    private static boolean isWebUrl(@Nullable String url) {
        if (url == null || url.length() > MAX_RETURN_URL_LENGTH) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return uri.getHost() != null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (URISyntaxException e) {
            return false;
        }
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
