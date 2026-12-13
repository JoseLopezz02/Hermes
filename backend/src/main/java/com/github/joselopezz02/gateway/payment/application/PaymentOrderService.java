package com.github.joselopezz02.gateway.payment.application;

import com.github.joselopezz02.gateway.config.i18n.MessageResolver;
import com.github.joselopezz02.gateway.exception.BadRequestException;
import com.github.joselopezz02.gateway.exception.UnprocessableContentException;
import com.github.joselopezz02.gateway.payment.adapter.db.PaymentOrderRepository;
import com.github.joselopezz02.gateway.payment.adapter.web.response.AuthorizeResponse;
import com.github.joselopezz02.gateway.payment.domain.IdempotencyKey;
import com.github.joselopezz02.gateway.payment.domain.PaymentCurrency;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderModel;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderStatus;
import com.github.joselopezz02.gateway.util.HashUtil;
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

        if(amount <= 0 || !PaymentCurrency.validCurrency(currency)){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.payment.creation.data"));
        }
        if(!IdempotencyKey.validKey(idempotencyKey)){
            throw new BadRequestException(messageResolver.getMessage("error.idempotency.key.invalid"));
        }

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

    private String buildRequestHash(long amount, String currency) {
        return HashUtil.sha256(amount + "|" + currency);
    }

    @Transactional
    public AuthorizeResponse authorizePayment(UUID id) {
        return null;
    }
}
