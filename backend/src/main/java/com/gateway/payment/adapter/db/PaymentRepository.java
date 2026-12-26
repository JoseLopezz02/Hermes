package com.gateway.payment.adapter.db;

import com.gateway.payment.domain.IdempotencyKey;
import com.gateway.payment.domain.PaymentChallenge;
import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;
import com.gateway.payment.domain.RefundStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PaymentRepository {

    private final JdbcClient jdbcClient;


    public PaymentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }


    public PaymentOrderModel savePaymentOrder(UUID merchantId, long amount, String currency, PaymentOrderStatus status) {
        return jdbcClient.sql("""
                    INSERT INTO payment_order (merchant_id, amount, currency, status)
                        VALUES (:merchantId, :amount, :currency, :status)
                    RETURNING id, merchant_id, amount, currency, status, created_at, acquirer_reference
                """)
                .param("merchantId", merchantId)
                .param("amount", amount)
                .param("currency", currency)
                .param("status", status.name())
                .query(PaymentOrderModel.class)
                .single();
    }

    /**
     * Adds one line to the payment's history: the status it has just reached. Call it in the same
     * transaction as the change itself, so a payment and its history can't disagree.
     */
    public void savePaymentEvent(UUID paymentId, PaymentOrderStatus status) {
        jdbcClient.sql("""
                    INSERT INTO payment_event (payment_id, status)
                        VALUES (:paymentId, :status)
                """)
                .param("paymentId", paymentId)
                .param("status", status.name())
                .update();
    }

    public int saveIdempotencyKey(UUID merchantId, String idempotencyKey, String requestHash) {
        return jdbcClient.sql("""
                INSERT INTO idempotency_key (merchant_id, key, request_hash)
                    values (:merchant_id, :key, :request_hash)
                ON CONFLICT DO NOTHING
            """)
                .param("merchant_id", merchantId)
                .param("key", idempotencyKey)
                .param("request_hash", requestHash)
                .update();
    }

    public void savePaymentOfKey(UUID merchantId, String idempotencyKey, UUID paymentId) {
        jdbcClient.sql("""
                    UPDATE idempotency_key
                        SET payment_id = :paymentId
                    WHERE merchant_id = :merchantId
                      AND key = :key
                """)
                .param("paymentId", paymentId)
                .param("merchantId", merchantId)
                .param("key", idempotencyKey)
                .update();
    }

    public IdempotencyKey findIdempotencyKey(UUID merchantId, String idempotencyKey) {
        return jdbcClient.sql("""
                    SELECT request_hash, payment_id
                        FROM idempotency_key
                    WHERE merchant_id = :merchantId
                      AND key = :key
                """)
                .param("merchantId", merchantId)
                .param("key", idempotencyKey)
                .query(IdempotencyKey.class)
                .single();
    }

    public PaymentOrderModel findPaymentOrder(UUID merchantId, UUID paymentId) {
        return jdbcClient.sql("""
                    SELECT id, merchant_id, amount, currency, status, created_at, acquirer_reference
                        FROM payment_order
                    WHERE id = :paymentId
                      AND merchant_id = :merchantId
                """)
                .param("paymentId", paymentId)
                .param("merchantId", merchantId)
                .query(PaymentOrderModel.class)
                .single();
    }


    public Optional<PaymentOrderModel> moveStatus(UUID merchantId,
                                                  UUID paymentId,
                                                  PaymentOrderStatus from,
                                                  PaymentOrderStatus to) {
        return moveStatus(merchantId, paymentId, from, to, null);
    }


    public Optional<PaymentOrderModel> moveStatus(UUID merchantId,
                                                  UUID paymentId,
                                                  PaymentOrderStatus from,
                                                  PaymentOrderStatus to,
                                                  @Nullable String acquirerReference) {
        return jdbcClient.sql("""
                            UPDATE payment_order
                                SET status = :to,
                                    acquirer_reference = COALESCE(acquirer_reference, :acquirerReference),
                                    updated_at = now()
                            WHERE id = :paymentId
                            AND merchant_id = :merchantId
                            AND status = :from
                            RETURNING id, merchant_id, amount, currency, status, created_at, acquirer_reference
                        """)
                .param("to", to.name())
                .param("acquirerReference", acquirerReference)
                .param("paymentId", paymentId)
                .param("merchantId", merchantId)
                .param("from", from.name())
                .query(PaymentOrderModel.class)
                .optional();
    }

    /** Points the payment at its card in the vault. Returns false when no row matched. */
    public boolean saveCardToken(UUID merchantId, UUID paymentId, UUID cardToken) {
        return jdbcClient.sql("""
                            UPDATE payment_order
                                SET card_token = :cardToken,
                                    updated_at = now()
                            WHERE id = :paymentId
                            AND merchant_id = :merchantId
                        """)
                .param("cardToken", cardToken)
                .param("paymentId", paymentId)
                .param("merchantId", merchantId)
                .update() == 1;
    }

    public void forgetCardToken(UUID paymentId) {
        jdbcClient.sql("""
                            UPDATE payment_order
                                SET card_token = NULL,
                                    updated_at = now()
                            WHERE id = :paymentId
                        """)
                .param("paymentId", paymentId)
                .update();
    }

    public void saveChallenge(UUID paymentId,
                              String tokenHash,
                              String acsUrl,
                              String creq,
                              String messageVersion,
                              String returnUrl,
                              Instant createdAt,
                              Instant expiresAt) {
        jdbcClient.sql("""
                    INSERT INTO payment_challenge (payment_order_id, token_hash, acs_url, creq, message_version,
                                                   return_url, created_at, expires_at)
                        VALUES (:paymentId, :tokenHash, :acsUrl, :creq, :messageVersion,
                                :returnUrl, :createdAt, :expiresAt)
                """)
                .param("paymentId", paymentId)
                .param("tokenHash", tokenHash)
                .param("acsUrl", acsUrl)
                .param("creq", creq)
                .param("messageVersion", messageVersion)
                .param("returnUrl", returnUrl)
                .param("createdAt", createdAt.atOffset(ZoneOffset.UTC)) // the driver binds no Instant
                .param("expiresAt", expiresAt.atOffset(ZoneOffset.UTC))
                .update();
    }

    public Optional<PaymentChallenge> findChallenge(String tokenHash) {
        return jdbcClient.sql("""
                    SELECT p.id AS payment_id, p.merchant_id, p.amount, p.currency, p.status, p.card_token,
                           c.acs_url, c.creq, c.message_version, c.return_url, c.expires_at
                        FROM payment_challenge c
                        JOIN payment_order p ON p.id = c.payment_order_id
                    WHERE c.token_hash = :tokenHash
                """)
                .param("tokenHash", tokenHash)
                .query(PaymentChallenge.class)
                .optional();
    }

    public UUID saveRefund(UUID paymentId, long amount, RefundStatus status) {
        return jdbcClient.sql("""
                    INSERT INTO payment_refund (payment_order_id, amount, status)
                        VALUES (:paymentId, :amount, :status)
                    RETURNING id
                """)
                .param("paymentId", paymentId)
                .param("amount", amount)
                .param("status", status.name())
                .query(UUID.class)
                .single();
    }


    public boolean moveRefundStatus(UUID refundId, RefundStatus from, RefundStatus to) {
        return jdbcClient.sql("""
                    UPDATE payment_refund
                        SET status = :to
                    WHERE id = :refundId
                      AND status = :from
                """)
                .param("to", to.name())
                .param("refundId", refundId)
                .param("from", from.name())
                .update() == 1;
    }
}
