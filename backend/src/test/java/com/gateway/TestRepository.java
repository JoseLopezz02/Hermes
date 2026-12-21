package com.gateway;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.gateway.merchant.application.MerchantAuthService;


public class TestRepository {

	private final JdbcClient jdbcClient;

	public TestRepository(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	// The rows a test starts from

	/** An active shop whose API key is {@code apiKey}. */
	public UUID newMerchant(String apiKey) {
		return newMerchant(apiKey, "ACTIVE");
	}

	public UUID newMerchant(String apiKey, String status) {
		return jdbcClient.sql("""
				INSERT INTO merchant (status, name, api_key_hash)
				VALUES (:status, 'Test shop', :apiKeyHash)
				RETURNING id
				""")
				.param("status", status)
				.param("apiKeyHash", MerchantAuthService.hashApiKey(apiKey))
				.query(UUID.class)
				.single();
	}

	/** A payment of 100.00 EUR already in {@code status}, with no events. */
	public UUID newPayment(UUID merchant, String status, String acquirerReference) {
		return jdbcClient.sql("""
				INSERT INTO payment_order (merchant_id, amount, currency, status, acquirer_reference)
				VALUES (:merchantId, 10000, 'EUR', :status, :acquirerReference)
				RETURNING id
				""")
				.param("merchantId", merchant)
				.param("status", status)
				.param("acquirerReference", acquirerReference)
				.query(UUID.class)
				.single();
	}

	// What the app saved

	public List<SavedPayment> paymentsOf(UUID merchant) {
		return jdbcClient.sql("""
				SELECT id, amount, currency, status, acquirer_reference
				FROM payment_order
				WHERE merchant_id = :merchantId
				""")
				.param("merchantId", merchant)
				.query(SavedPayment.class)
				.list();
	}

	public SavedPayment payment(UUID id) {
		return jdbcClient.sql("""
				SELECT id, amount, currency, status, acquirer_reference
				FROM payment_order
				WHERE id = :id
				""")
				.param("id", id)
				.query(SavedPayment.class)
				.single();
	}

	public String statusOf(UUID payment) {
		return payment(payment).status();
	}

	// Read through the record: JdbcClient's single() refuses a lone NULL column, and the reference is null until the bank approves
	public String referenceOf(UUID payment) {
		return payment(payment).acquirerReference();
	}

	/** The statuses the payment reached, oldest first (the ids are uuidv7, so they sort by time). */
	public List<String> eventStatuses(UUID payment) {
		return jdbcClient.sql("SELECT status FROM payment_event WHERE payment_id = :id ORDER BY id")
				.param("id", payment)
				.query(String.class)
				.list();
	}

	/** Each refund of the payment as "amount status", oldest first. */
	public List<String> refundsOf(UUID payment) {
		return jdbcClient.sql("""
				SELECT amount || ' ' || status
				FROM payment_refund
				WHERE payment_order_id = :id
				ORDER BY id
				""")
				.param("id", payment)
				.query(String.class)
				.list();
	}

	public boolean keyIsSaved(UUID merchant, String idempotencyKey) {
		return jdbcClient.sql("SELECT count(*) FROM idempotency_key WHERE merchant_id = :merchantId AND key = :key")
				.param("merchantId", merchant)
				.param("key", idempotencyKey)
				.query(Long.class)
				.single() > 0;
	}

	public UUID paymentOfKey(UUID merchant, String idempotencyKey) {
		return jdbcClient.sql("SELECT payment_id FROM idempotency_key WHERE merchant_id = :merchantId AND key = :key")
				.param("merchantId", merchant)
				.param("key", idempotencyKey)
				.query(UUID.class)
				.single();
	}

	/** A {@code payment_order} row as the database holds it. */
	public record SavedPayment(UUID id, long amount, String currency, String status, String acquirerReference) {
	}

}
