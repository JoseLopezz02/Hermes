package com.gateway.payment.adapter.web;

import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.request.CreatePaymentRequest;
import com.gateway.payment.adapter.web.response.AuthorizeResponse;
import com.gateway.payment.adapter.web.response.PaymentResponse;
import com.gateway.payment.application.PaymentOrderService;
import com.gateway.payment.domain.IdempotencyKey;
import com.gateway.payment.domain.PaymentOrderModel;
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
                                                         @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                         String idempotencyKey,
                                                         @RequestBody CreatePaymentRequest req) {


        // YOU FORGOT TO ADD A FRAUD CHECK !!!!!!
        PaymentOrderModel payment = paymentOrderService.createPaymentOrder(
                merchant.id(),
                req.amount(),
                req.currency(),
                idempotencyKey
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(PaymentResponse.from(payment));
    }

    @PostMapping("/payment/{id}/authorize")
    public ResponseEntity<AuthorizeResponse> authorize(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                       AuthenticatedMerchant merchant,
                                                       @PathVariable UUID id,
                                                       @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                       String idempotencyKey,
                                                       @RequestBody AuthorizeRequest request) {


        AuthorizeResponse authorize = paymentOrderService.authorizePayment(merchant, idempotencyKey, id, request);
        return ResponseEntity.status(HttpStatus.OK).body(authorize);
    }

}
