package com.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.gateway.TestcontainersConfiguration;
import com.gateway.merchant.application.MerchantAuthService;
import com.gateway.payment.adapter.db.PaymentOrderRepository;
import com.gateway.payment.application.PaymentOrderService;

/** Creating a payment, from the HTTP request to the rows in PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class CreatePaymentTest {

	private static final String HUNDRED_EUROS = """
			{"amount": 10000, "currency": "EUR"}
			""";

	private final MockMvcTester mvc;
	private final JdbcClient jdbcClient;
	private final PaymentOrderService paymentOrderService;

	/** The real repository; one test makes its second INSERT fail. */
	@MockitoSpyBean
	private PaymentOrderRepository paymentOrderRepository;

	private String apiKey;
	private UUID merchantId;

	CreatePaymentTest(@Autowired MockMvcTester mvc, @Autowired JdbcClient jdbcClient,
			@Autowired PaymentOrderService paymentOrderService) {
		this.mvc = mvc;
		this.jdbcClient = jdbcClient;
		this.paymentOrderService = paymentOrderService;
	}

	@BeforeEach
	void newMerchant() {
		apiKey = "sk_test_" + UUID.randomUUID();
		merchantId = jdbcClient.sql("""
				INSERT INTO merchant (status, name, api_key_hash)
				VALUES ('ACTIVE', 'Test shop', :apiKeyHash)
				RETURNING id
				""")
				.param("apiKeyHash", MerchantAuthService.hashApiKey(apiKey))
				.query(UUID.class)
				.single();
	}

	@Test
	void savesThePaymentAndItsFirstEvent() {
		MvcTestResult result = createPayment("""
				{"amount": 10000, "currency": "EUR"}
				""");

		assertThat(result).hasStatus(HttpStatus.CREATED);
		assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("CREATED");
		assertThat(result).bodyJson().extractingPath("$.amount").isEqualTo(10000);
		assertThat(result).bodyJson().extractingPath("$.currency").isEqualTo("EUR");

		assertThat(savedPayments()).singleElement().satisfies(payment -> {
			assertThat(result).bodyJson().extractingPath("$.id").isEqualTo(payment.id().toString());
			assertThat(payment.amount()).isEqualTo(10000);
			assertThat(payment.currency()).isEqualTo("EUR");
			assertThat(payment.status()).isEqualTo("CREATED");
			assertThat(eventStatuses(payment.id())).containsExactly("CREATED");
		});
	}

	@Test
	void ifTheEventCannotBeSavedThePaymentIsNotSavedEither() {
		doThrow(new DataIntegrityViolationException("Simulated: the event can't be saved"))
				.when(paymentOrderRepository).savePaymentEvent(any(), any());

		assertThatThrownBy(() -> paymentOrderService.createPaymentOrder(
				merchantId,
				10000,
				"EUR",
				"key-has-test")
		).isInstanceOf(DataIntegrityViolationException.class);

		assertThat(savedPayments()).isEmpty();
	}

	@Test
	void anAmountOfZeroGets400AndSavesNothing() {
		MvcTestResult result = createPayment("""
				{"amount": 0, "currency": "EUR"}
				""");

		assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(savedPayments()).isEmpty();
	}

	@Test
	void aCurrencyOutsideTheListGets400AndSavesNothing() {
		// EURO must not reach the database: the column holds 3 letters, and its error would be a 500
		for (String currency : List.of("ZZZ", "EURO", "eur")) {
			MvcTestResult result = createPayment("""
					{"amount": 10000, "currency": "%s"}
					""".formatted(currency));

			assertThat(result).as(currency).hasStatus(HttpStatus.BAD_REQUEST);
		}
		assertThat(createPayment("""
				{"amount": 10000}
				""")).as("no currency").hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(savedPayments()).isEmpty();
	}

	@Test
	void aBodyThatCannotBeReadGets400AndSavesNothing() {
		Map<String, String> bodies = Map.of(
				"no body", "",
				"broken JSON", """
						{"amount": 10000,
						""",
				"no amount", """
						{"currency": "EUR"}
						""",
				"text in the amount", """
						{"amount": "ten", "currency": "EUR"}
						""");

		bodies.forEach((name, body) -> {
			MvcTestResult result = createPayment(body);

			assertThat(result).as(name).hasStatus(HttpStatus.BAD_REQUEST);
			// Our own text, not Jackson's: that one repeats what was sent
			assertThat(result).as(name).bodyJson().extractingPath("$.message")
					.isEqualTo("The request body is missing or could not be read.");
		});
		assertThat(savedPayments()).isEmpty();
	}

	@Test
	void aRetryWithTheSameKeyGetsTheFirstPayment() {
		createPayment("order-1", HUNDRED_EUROS);
		// The same request, even with its fields in another order
		MvcTestResult retry = createPayment("order-1", """
				{"currency": "EUR", "amount": 10000}
				""");

		assertThat(retry).hasStatus(HttpStatus.CREATED);
		assertThat(savedPayments()).singleElement().satisfies(payment -> {
			assertThat(retry).bodyJson().extractingPath("$.id").isEqualTo(payment.id().toString());
			assertThat(eventStatuses(payment.id())).containsExactly("CREATED");
		});
	}

	@Test
	void aRetryReadsTheFirstPaymentAfterTheTransactionEnds() {
		// A cache can answer this read. Inside the transaction, a cache that doesn't answer would keep
		// the database connection, and a few retries would leave none for the other shops
		AtomicBoolean insideTransaction = new AtomicBoolean(true);
		doAnswer(call -> {
			insideTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
			return call.callRealMethod();
		}).when(paymentOrderRepository).findPaymentOrder(any(), any());

		createPayment("order-1", HUNDRED_EUROS);
		createPayment("order-1", HUNDRED_EUROS);

		assertThat(insideTransaction).isFalse();
	}

	@Test
	void aKeyReusedForAnotherRequestGets422AndSavesNothing() {
		createPayment("order-1", HUNDRED_EUROS);

		assertThat(createPayment("order-1", """
				{"amount": 99900, "currency": "EUR"}
				""")).as("another amount").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
		assertThat(createPayment("order-1", """
				{"amount": 10000, "currency": "USD"}
				""")).as("another currency").hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);

		assertThat(savedPayments()).singleElement().satisfies(payment -> {
			assertThat(payment.amount()).isEqualTo(10000);
			assertThat(payment.currency()).isEqualTo("EUR");
		});
	}

	@Test
	void requestsWithTheSameKeyAtTheSameTimeCreateOnePayment() throws Exception {
		int requests = 8;
		int rounds = 20;
		CyclicBarrier allAtOnce = new CyclicBarrier(requests);

		try (ExecutorService pool = Executors.newFixedThreadPool(requests)) {
			for (int round = 0; round < rounds; round++) {
				String key = "order-" + round;
				// Straight to the service: over HTTP, the rate limit would refuse most of them
				Callable<UUID> request = () -> {
					allAtOnce.await();
					return paymentOrderService.createPaymentOrder(merchantId, 10000, "EUR", key).id();
				};

				Set<UUID> paymentIds = new HashSet<>();
				for (Future<UUID> answer : pool.invokeAll(Collections.nCopies(requests, request))) {
					paymentIds.add(answer.get());
				}
				assertThat(paymentIds).as("payments for %s", key).hasSize(1);
			}
		}

		assertThat(savedPayments()).hasSize(rounds);
	}

	@Test
	void ifTheFirstRequestFailsItsKeyIsFreeAgain() {
		doThrow(new DataIntegrityViolationException("Simulated: the event can't be saved"))
				.doCallRealMethod()
				.when(paymentOrderRepository).savePaymentEvent(any(), any());

		assertThatThrownBy(() -> paymentOrderService.createPaymentOrder(merchantId, 10000, "EUR", "order-1"))
				.isInstanceOf(DataIntegrityViolationException.class);
		MvcTestResult retry = createPayment("order-1", HUNDRED_EUROS);

		assertThat(retry).hasStatus(HttpStatus.CREATED);
		assertThat(savedPayments()).hasSize(1);
	}

	@Test
	void aRefusedPaymentDoesNotUseUpItsKey() {
		assertThat(createPayment("order-1", """
				{"amount": 0, "currency": "EUR"}
				""")).hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(createPayment("order-1", HUNDRED_EUROS)).hasStatus(HttpStatus.CREATED);
	}

	@Test
	void twoShopsCanUseTheSameKey() {
		createPayment("order-1", HUNDRED_EUROS);
		UUID paymentOfTheFirstShop = savedPayments().getFirst().id();

		newMerchant();
		MvcTestResult secondShop = createPayment("order-1", HUNDRED_EUROS);

		assertThat(secondShop).hasStatus(HttpStatus.CREATED);
		assertThat(secondShop).bodyJson().extractingPath("$.id").isNotEqualTo(paymentOfTheFirstShop.toString());
	}

	@Test
	void aMissingOrInvalidKeyGets400AndSavesNothing() {
		assertThat(createPayment(null, HUNDRED_EUROS)).as("no header").hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(createPayment("", HUNDRED_EUROS)).as("empty").hasStatus(HttpStatus.BAD_REQUEST);
		// 256 characters must not reach the database: the column holds 255, and its error would be a 500
		assertThat(createPayment("k".repeat(256), HUNDRED_EUROS)).as("too long").hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(savedPayments()).isEmpty();
	}

	/** A new payment: each call has its own key. */
	private MvcTestResult createPayment(String json) {
		return createPayment(UUID.randomUUID().toString(), json);
	}

	private MvcTestResult createPayment(String idempotencyKey, String json) {
		MockMvcTester.MockMvcRequestBuilder request = mvc.post().uri("/api/v1/payment")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json);
		if (idempotencyKey != null) {
			request.header("Idempotency-Key", idempotencyKey);
		}
		return request.exchange();
	}

	private List<SavedPayment> savedPayments() {
		return jdbcClient.sql("SELECT id, amount, currency, status FROM payment_order WHERE merchant_id = :merchantId")
				.param("merchantId", merchantId)
				.query(SavedPayment.class)
				.list();
	}

	private List<String> eventStatuses(UUID paymentId) {
		return jdbcClient.sql("SELECT status FROM payment_event WHERE payment_id = :paymentId ORDER BY created_at, id")
				.param("paymentId", paymentId)
				.query(String.class)
				.list();
	}

	private record SavedPayment(UUID id, long amount, String currency, String status) {
	}

}
