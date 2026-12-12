package com.github.joselopezz02.gateway.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import java.util.List;
import java.util.UUID;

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

import com.github.joselopezz02.gateway.TestcontainersConfiguration;
import com.github.joselopezz02.gateway.merchant.MerchantAuthService;
import com.github.joselopezz02.gateway.payment.adapter.db.PaymentOrderRepository;
import com.github.joselopezz02.gateway.payment.application.PaymentOrderService;

/** Creating a payment, from the HTTP request to the rows in PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class CreatePaymentTest {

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

		assertThatThrownBy(() -> paymentOrderService.createPaymentOrder(merchantId, 10000, "EUR"))
				.isInstanceOf(DataIntegrityViolationException.class);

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

	private MvcTestResult createPayment(String json) {
		return mvc.post().uri("/api/v1/payment")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
				.contentType(MediaType.APPLICATION_JSON)
				.content(json)
				.exchange();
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
