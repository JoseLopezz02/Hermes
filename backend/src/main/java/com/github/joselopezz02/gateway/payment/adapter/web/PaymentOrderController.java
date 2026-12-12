package com.github.joselopezz02.gateway.payment.adapter.web;

import com.github.joselopezz02.gateway.config.security.AuthenticatedMerchant;
import com.github.joselopezz02.gateway.payment.adapter.web.request.CreatePaymentRequest;
import com.github.joselopezz02.gateway.payment.adapter.web.response.PaymentResponse;
import com.github.joselopezz02.gateway.payment.application.PaymentOrderService;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class PaymentOrderController {

    private final PaymentOrderService paymentOrderService;

    public PaymentOrderController(PaymentOrderService paymentOrderService) {
        this.paymentOrderService = paymentOrderService;
    }


    @PostMapping("/payment")
    public ResponseEntity<PaymentResponse> createPayment(@AuthenticationPrincipal(errorOnInvalidType = true) AuthenticatedMerchant merchant,
                                                         @RequestBody CreatePaymentRequest req){

        PaymentOrderModel model = paymentOrderService.createPaymentOrder(merchant.id(), req.amount(), req.currency());
        return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(model));
    }

}
