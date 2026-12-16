package com.gateway.payment.application;

import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.config.i18n.MessageResolver;
import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.exception.BadRequestException;
import com.gateway.exception.ConflictException;
import com.gateway.exception.UnprocessableContentException;
import com.gateway.payment.adapter.db.PaymentOrderRepository;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.response.AuthorizeResponse;
import com.gateway.payment.domain.IdempotencyKey;
import com.gateway.payment.domain.PaymentCurrency;
import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;
import com.gateway.util.CardValidationUtil;
import com.gateway.util.HashUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.UUID;

@Service
public class PaymentOrderService {

    private final MessageResolver messageResolver;
    private final PaymentOrderRepository paymentOrderRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public PaymentOrderService(MessageResolver messageResolver,
                               PaymentOrderRepository paymentOrderRepository,
                               TransactionTemplate transactionTemplate, Clock clock) {
        this.messageResolver = messageResolver;
        this.paymentOrderRepository = paymentOrderRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public PaymentOrderModel createPaymentOrder(UUID merchantId,
                                                long amount,
                                                String currency,
                                                String idempotencyKey) {

        validateCreatePayment(amount, currency, idempotencyKey);

        String requestHash = HashUtil.requestHash(amount, currency);

        // All rows are in one transaction: if one can't be saved, none is, and the key is free again
        PaymentOrderModel newPayment = transactionTemplate.execute(_ -> {

            // If another request is using the same key right now, this INSERT waits until that one ends
            int count = paymentOrderRepository.saveIdempotencyKey(merchantId, idempotencyKey, requestHash);
            if(count == 0){
                return null; // key already used: nothing to save
            }

            // key is new
            PaymentOrderModel payment = paymentOrderRepository.savePaymentOrder(merchantId, amount, currency, PaymentOrderStatus.CREATED);
            paymentOrderRepository.savePaymentEvent(payment.id(), payment.status());
            paymentOrderRepository.savePaymentOfKey(merchantId, idempotencyKey, payment.id());
            return payment;
        });

        if(newPayment != null){
            return newPayment;
        }

        IdempotencyKey usedKey = paymentOrderRepository.findIdempotencyKey(merchantId, idempotencyKey);
        if(!usedKey.requestHash().equals(requestHash)){
            throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
        }

        return paymentOrderRepository.findPaymentOrder(merchantId, usedKey.paymentId());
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

        Boolean isNewKey = transactionTemplate.execute(_ ->{
            int count = paymentOrderRepository.saveIdempotencyKey(merchant.id(), idempotencyKey, requestHash);
            if(count == 0){
                return false;
            }


            int updated = paymentOrderRepository.authorizing(
                    paymentId,
                    PaymentOrderStatus.AUTHORIZING,
                    merchant.id()
            );

            if(updated == 0) throw new ConflictException(messageResolver.getMessage("error.payment.status.invalid"));


            paymentOrderRepository.savePaymentEvent(paymentId, PaymentOrderStatus.AUTHORIZING);
            paymentOrderRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

            return true;
        });

        if(!isNewKey){

            // A retry: answer with the result of the first call, without calling the bank again
            IdempotencyKey usedKey = paymentOrderRepository.findIdempotencyKey(merchant.id(), idempotencyKey);
            if(!usedKey.requestHash().equals(requestHash)){
                throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
            }

            // Read it again: the first call may have changed the payment since the read above
            PaymentOrderModel currentPayment = paymentOrderRepository.findPaymentOrder(merchant.id(), usedKey.paymentId());
            if(currentPayment.status() == PaymentOrderStatus.AUTHORIZING){
                throw new ConflictException(messageResolver.getMessage("error.authorizing"));
            }

            return AuthorizeResponse.from(currentPayment);
        }

        // on implementing this also let's start the fraud check
        // 5. Call the acquirer. Card from the request, amount from the saved payment.
        // Until that is built, NoAnswer is the safe placeholder: it never approves or fails a payment
        AcquirerAnswer answer = new AcquirerAnswer.NoAnswer();

        // save bank response
        transactionTemplate.executeWithoutResult(_ -> {
            switch(answer) {
                case AcquirerAnswer.Approved(String acquirerReference) ->
                        saveAuthorizationResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZED, acquirerReference);
                case AcquirerAnswer.Declined _ ->
                        saveAuthorizationResult(merchant.id(), paymentId, PaymentOrderStatus.FAILED, null);
                // The bank may have approved it: save nothing, so the payment stays AUTHORIZING
                case AcquirerAnswer.NoAnswer _ -> { }
            }
        });

        return AuthorizeResponse.from(paymentOrderRepository.findPaymentOrder(merchant.id(), paymentId));
    }

    private void saveAuthorizationResult(UUID merchantId, UUID paymentId, PaymentOrderStatus result, String acquirerReference) {
        int updated = paymentOrderRepository.saveAuthorizationResult(merchantId, paymentId, result, acquirerReference);
        if(updated == 0){
            // Only this call moves a payment out of AUTHORIZING, so this is a bug and not a wrong request
            throw new IllegalStateException("Payment %s is no longer AUTHORIZING".formatted(paymentId));
        }

        paymentOrderRepository.savePaymentEvent(paymentId, result);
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

        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }
    }
}
