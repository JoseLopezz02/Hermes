package com.gateway.payment.adapter.web;

import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.request.CreatePaymentRequest;
import com.gateway.payment.adapter.web.request.RefundRequest;
import com.gateway.payment.adapter.web.response.*;
import com.gateway.payment.application.PaymentOrderService;
import com.gateway.payment.domain.IdempotencyKey;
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
    public ResponseEntity<PaymentOrderResponse> createPayment(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                         AuthenticatedMerchant merchant,
                                                              @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                         String idempotencyKey,
                                                              @RequestBody CreatePaymentRequest req) {


        PaymentOrderResponse payment = paymentOrderService.createPaymentOrder(
                merchant.id(),
                req.amount(),
                req.currency(),
                idempotencyKey
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(payment);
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

    @PostMapping("/payment/{id}/capture")
    public ResponseEntity<CaptureResponse> capture(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                   AuthenticatedMerchant merchant,
                                                   @PathVariable UUID id,
                                                   @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                       String idempotencyKey){

        CaptureResponse capture = paymentOrderService.capturePayment(merchant,id, idempotencyKey);
        return ResponseEntity.status(HttpStatus.OK).body(capture);
    }


    @PostMapping("/payment/{id}/refund")
    public ResponseEntity<RefundResponse> refund(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                 AuthenticatedMerchant merchant,
                                                 @PathVariable UUID id,
                                                 @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                 String idempotencyKey,
                                                 @RequestBody RefundRequest request){

        RefundResponse refund = paymentOrderService.refundPayment(merchant, id, idempotencyKey, request);
        return ResponseEntity.status(HttpStatus.OK).body(refund);
    }

    @PostMapping("/payment/{id}/void")
    public ResponseEntity<VoidResponse> voidPayment(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                    AuthenticatedMerchant merchant,
                                                    @PathVariable UUID id,
                                                    @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                    String idempotencyKey){


        VoidResponse voidPayment = paymentOrderService.voidPayment(merchant, id, idempotencyKey);
        return ResponseEntity.status(HttpStatus.OK).body(voidPayment);
    }


}
