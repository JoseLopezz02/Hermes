package com.github.joselopezz02.gateway.payment.adapter.web;

import com.github.joselopezz02.gateway.config.security.AuthenticatedMerchant;
import com.github.joselopezz02.gateway.payment.adapter.web.request.CreatePaymentRequest;
import com.github.joselopezz02.gateway.payment.adapter.web.response.AuthorizeResponse;
import com.github.joselopezz02.gateway.payment.adapter.web.response.PaymentResponse;
import com.github.joselopezz02.gateway.payment.application.PaymentOrderService;
import com.github.joselopezz02.gateway.payment.domain.IdempotencyKey;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PaymentOrderController {

    private final PaymentOrderService paymentOrderService;

    public PaymentOrderController(PaymentOrderService paymentOrderService) {
        this.paymentOrderService = paymentOrderService;
    }


    @PostMapping("/payment")
    public ResponseEntity<PaymentResponse> createPayment(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                             AuthenticatedMerchant merchant,
                                                         @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER) String idempotencyKey,
                                                         @RequestBody CreatePaymentRequest req){


        PaymentOrderModel payment = paymentOrderService.createPaymentOrder(
                merchant.id(),
                req.amount(),
                req.currency(),
                idempotencyKey
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(payment));
    }

    @PostMapping("/payment/{id}/authorize")
    public ResponseEntity<AuthorizeResponse> authorize(@PathVariable UUID id){


        AuthorizeResponse authorize = paymentOrderService.authorizePayment(id);
        return ResponseEntity.status(HttpStatus.OK).body(AuthorizeResponse.from(authorize));
    }

}
