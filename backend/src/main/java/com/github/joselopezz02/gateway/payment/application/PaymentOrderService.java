package com.github.joselopezz02.gateway.payment.application;

import com.github.joselopezz02.gateway.config.i18n.MessageResolver;
import com.github.joselopezz02.gateway.exception.BadRequestException;
import com.github.joselopezz02.gateway.payment.adapter.db.PaymentOrderRepository;
import com.github.joselopezz02.gateway.payment.domain.PaymentCurrency;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderModel;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PaymentOrderService {

    private final MessageResolver messageResolver;
    private final PaymentOrderRepository paymentOrderRepository;

    public PaymentOrderService(MessageResolver messageResolver,
                               PaymentOrderRepository paymentOrderRepository) {
        this.messageResolver = messageResolver;
        this.paymentOrderRepository = paymentOrderRepository;
    }

    @Transactional
    public PaymentOrderModel createPaymentOrder(UUID merchantId, long amount, String currency) {
        if(amount <= 0 || !PaymentCurrency.validCurrency(currency)){
            throw new BadRequestException(messageResolver.getMessage("error.invalid.payment.creation.data"));
        }

        // Both rows are in one transaction: if the event can't be saved, the payment isn't saved either
        PaymentOrderModel payment = paymentOrderRepository.savePaymentOrder(merchantId, amount, currency, PaymentOrderStatus.CREATED);
        paymentOrderRepository.savePaymentEvent(payment.id(), payment.status());

        return payment;
    }
}
