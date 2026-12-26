package com.gateway.payment.adapter.web;

import com.gateway.config.security.AuthenticatedMerchant;
import com.gateway.payment.adapter.web.request.AuthorizeRequest;
import com.gateway.payment.adapter.web.request.CreatePaymentRequest;
import com.gateway.payment.adapter.web.request.RefundRequest;
import com.gateway.payment.adapter.web.response.*;
import com.gateway.payment.application.PaymentService;
import com.gateway.payment.domain.IdempotencyKey;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }


    @PostMapping("/payment")
    public ResponseEntity<PaymentOrderResponse> createPayment(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                         AuthenticatedMerchant merchant,
                                                              @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                         String idempotencyKey,
                                                              @RequestBody CreatePaymentRequest req) {


        PaymentOrderResponse payment = paymentService.createPaymentOrder(
                merchant.id(),
                paymentService.minorUnits(req.amount()),
                req.currency(),
                idempotencyKey
        );

        return ResponseEntity.status(HttpStatus.CREATED).body(payment);
    }

    @GetMapping("/payment/{id}")
    public ResponseEntity<PaymentOrderResponse> getPayment(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                           AuthenticatedMerchant merchant,
                                                           @PathVariable UUID id) {

        return ResponseEntity.ok(paymentService.findPayment(merchant.id(), id));
    }

    @PostMapping("/payment/{id}/authorize")
    public ResponseEntity<AuthorizeResponse> authorize(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                       AuthenticatedMerchant merchant,
                                                       @PathVariable UUID id,
                                                       @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                       String idempotencyKey,
                                                       @RequestBody AuthorizeRequest request) {


        AuthorizeResponse authorize = paymentService.authorizePayment(merchant, idempotencyKey, id, request);
        return ResponseEntity.status(HttpStatus.OK).body(authorize);
    }

    @PostMapping("/payment/{id}/capture")
    public ResponseEntity<CaptureResponse> capture(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                   AuthenticatedMerchant merchant,
                                                   @PathVariable UUID id,
                                                   @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                       String idempotencyKey){

        CaptureResponse capture = paymentService.capturePayment(merchant,id, idempotencyKey);
        return ResponseEntity.status(HttpStatus.OK).body(capture);
    }


    @PostMapping("/payment/{id}/refund")
    public ResponseEntity<RefundResponse> refund(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                 AuthenticatedMerchant merchant,
                                                 @PathVariable UUID id,
                                                 @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                 String idempotencyKey,
                                                 @RequestBody RefundRequest request){

        RefundResponse refund = paymentService.refundPayment(
                merchant,
                id,
                idempotencyKey,
                paymentService.minorUnits(request.amount())
        );
        return ResponseEntity.status(HttpStatus.OK).body(refund);
    }

    @PostMapping("/payment/{id}/void")
    public ResponseEntity<VoidResponse> voidPayment(@AuthenticationPrincipal(errorOnInvalidType = true)
                                                    AuthenticatedMerchant merchant,
                                                    @PathVariable UUID id,
                                                    @RequestHeader(IdempotencyKey.IDEMPOTENCY_HEADER)
                                                    String idempotencyKey){


        VoidResponse voidPayment = paymentService.voidPayment(merchant, id, idempotencyKey);
        return ResponseEntity.status(HttpStatus.OK).body(voidPayment);
    }
}
