package com.gateway.payment.application;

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
import com.gateway.util.HashUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Service
public class PaymentOrderService {

    private final MessageResolver messageResolver;
    private final PaymentOrderRepository paymentOrderRepository;
    private final TransactionTemplate transactionTemplate;

    public PaymentOrderService(MessageResolver messageResolver,
                               PaymentOrderRepository paymentOrderRepository,
                               TransactionTemplate transactionTemplate) {
        this.messageResolver = messageResolver;
        this.paymentOrderRepository = paymentOrderRepository;
        this.transactionTemplate = transactionTemplate;
    }

    public PaymentOrderModel createPaymentOrder(UUID merchantId,
                                                long amount,
                                                String currency,
                                                String idempotencyKey) {

        validateCreatePayment(amount, currency, idempotencyKey);

        String requestHash = buildRequestHash(amount, currency);

        // All rows are in one transaction: if one can't be saved, none is, and the key is free again
        PaymentOrderModel newPayment = transactionTemplate.execute(tx -> {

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

    private String buildRequestHash(long amount, String currency) {
        return HashUtil.sha256(amount + "|" + currency);
    }

    @Transactional
    public AuthorizeResponse authorizePayment(AuthenticatedMerchant merchant,
                                              String idempotencyKey,
                                              UUID paymentId,
                                              AuthorizeRequest request) {


        PaymentOrderModel payment = paymentOrderRepository.findPaymentOrder(merchant.id(),paymentId);
        if(payment.status() != PaymentOrderStatus.CREATED) throw new ConflictException("error.payment.status.invalid");


        //validateAuthorization();
        return null;
    }
}
