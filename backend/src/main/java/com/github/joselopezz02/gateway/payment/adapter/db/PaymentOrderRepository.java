package com.github.joselopezz02.gateway.payment.adapter.db;

import com.github.joselopezz02.gateway.payment.domain.PaymentOrderModel;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class PaymentOrderRepository {

    private final JdbcClient jdbcClient;


    public PaymentOrderRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }


    public PaymentOrderModel savePaymentOrder(UUID merchantId, long amount, String currency, PaymentOrderStatus status) {
        return jdbcClient.sql("""
                    INSERT INTO payment_order (merchant_id, amount, currency, status)
                        VALUES (:merchantId, :amount, :currency, :status)
                    RETURNING id, merchant_id, amount, currency, status, created_at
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
}
