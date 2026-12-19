package com.gateway.payment.application;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.config.i18n.MessageResolver;
import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.exception.BadRequestException;
import com.gateway.exception.ConflictException;
import com.gateway.exception.UnprocessableContentException;
import com.gateway.payment.adapter.db.PaymentOrderRepository;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.response.AuthorizeResponse;
import com.gateway.payment.adapter.web.response.CaptureResponse;
import com.gateway.payment.adapter.web.response.PaymentOrderResponse;
import com.gateway.payment.adapter.web.response.RefundResponse;
import com.gateway.payment.domain.IdempotencyKey;
import com.gateway.payment.domain.PaymentCurrency;
import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;
import com.gateway.util.CardValidationUtil;
import com.gateway.util.HashUtil;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentOrderService {

    private final MessageResolver messageResolver;
    private final PaymentOrderRepository paymentOrderRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Acquirer acquirer;

    public PaymentOrderService(MessageResolver messageResolver,
                               PaymentOrderRepository paymentOrderRepository,
                               TransactionTemplate transactionTemplate,
                               Clock clock,
                               Acquirer acquirer) {
        this.messageResolver = messageResolver;
        this.paymentOrderRepository = paymentOrderRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.acquirer = acquirer;
    }

    public PaymentOrderResponse createPaymentOrder(UUID merchantId,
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
            int count = paymentOrderRepository.saveIdempotencyKey(merchant.id(), idempotencyKey, requestHash);
            if(count == 0){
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

            return updated.get();
        });

        if(payment == null){

            // A retry: answer with the result of the first call, without calling the bank again
            IdempotencyKey usedKey = paymentOrderRepository.findIdempotencyKey(merchant.id(), idempotencyKey);
            if(!usedKey.requestHash().equals(requestHash)){
                throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
            }

            PaymentOrderModel currentPayment = paymentOrderRepository.findPaymentOrder(merchant.id(), usedKey.paymentId());
            if(currentPayment.status() == PaymentOrderStatus.AUTHORIZING){
                throw new ConflictException(messageResolver.getMessage("error.authorizing"));
            }

            return AuthorizeResponse.from(currentPayment);
        }


        // No transaction is open here: the bank can take seconds
        AcquirerAnswer answer = acquirer.authorize(new AuthorizationRequest(
                paymentId,
                payment.amount(),
                payment.currency(),
                request.cardNumber(),
                request.expiryMonth(),
                request.expiryYear(),
                request.cvc()
        ));


        PaymentOrderModel result = switch(answer) {
            case AcquirerAnswer.Approved(String acquirerReference) ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZING, PaymentOrderStatus.AUTHORIZED, acquirerReference);

            case AcquirerAnswer.Declined _, AcquirerAnswer.Rejected _ ->
                    saveResult(merchant.id(), paymentId, PaymentOrderStatus.AUTHORIZING, PaymentOrderStatus.FAILED, null);

            // The bank may have approved it: save nothing, so the payment stays AUTHORIZING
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

            int count = paymentOrderRepository.saveIdempotencyKey(merchant.id(), idempotencyKey, requestHash);
            if(count == 0){
                return null;
            }

            Optional<PaymentOrderModel> updated = paymentOrderRepository.moveStatus(
                    merchant.id(),
                    paymentId,
                    PaymentOrderStatus.AUTHORIZED,
                    PaymentOrderStatus.CAPTURING
            );

            checkUpdatedPaymentOrFail(merchant, paymentId, updated);

            paymentOrderRepository.savePaymentEvent(paymentId, PaymentOrderStatus.CAPTURING);
            paymentOrderRepository.savePaymentOfKey(merchant.id(), idempotencyKey, paymentId);

            return updated.get();
        });

        if(payment == null){

            // A retry: answer with what the first request did, without calling the bank again
            IdempotencyKey usedKey = paymentOrderRepository.findIdempotencyKey(merchant.id(), idempotencyKey);
            if(!usedKey.requestHash().equals(requestHash)){
                throw new UnprocessableContentException(messageResolver.getMessage("error.idempotency.key.reused"));
            }

            PaymentOrderModel currentPayment = paymentOrderRepository.findPaymentOrder(merchant.id(), usedKey.paymentId());
            if(currentPayment.status() == PaymentOrderStatus.CAPTURING){
                throw new ConflictException(messageResolver.getMessage("error.capturing"));
            }

            return CaptureResponse.from(currentPayment);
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


    public RefundResponse refundPayment(AuthenticatedMerchant merchant, UUID paymentId, String idempotencyKey) {
        return null;
    }



    private PaymentOrderModel saveResult(UUID merchantId,
                                         UUID paymentId,
                                         PaymentOrderStatus waiting,
                                         PaymentOrderStatus result,
                                         @Nullable String acquirerReference) {

        return transactionTemplate.execute(_ -> {
            PaymentOrderModel updated = paymentOrderRepository.moveStatus(
                    merchantId,
                    paymentId,
                    waiting,
                    result,
                    acquirerReference
            ).orElseThrow(() -> new IllegalStateException("Payment %s is no longer %s".formatted(paymentId, waiting)));

            paymentOrderRepository.savePaymentEvent(paymentId, result);

            return updated;
        });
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
