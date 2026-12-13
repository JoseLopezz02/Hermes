package com.github.joselopezz02.gateway.acquirer.adapter.simulated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.github.joselopezz02.gateway.acquirer.application.Acquirer;
import com.github.joselopezz02.gateway.acquirer.application.AcquirerAnswer;
import com.github.joselopezz02.gateway.acquirer.application.AuthorizationRequest;

/** What each test card does, and when the simulated bank exists at all. */
class SimulatedAcquirerTest {

	private static final Duration TIMEOUT = Duration.ofMillis(200);
	private static final Duration SLOW_ANSWER = Duration.ofMillis(100);
	private static final UUID PAYMENT_ID = UUID.fromString("01a26b0e-e0e6-7182-992e-7020016e6c09");

	private final Acquirer acquirer = new SimulatedAcquirer(TIMEOUT, SLOW_ANSWER);

	private final ApplicationContextRunner app = new ApplicationContextRunner()
			.withInitializer(context -> context.getBeanFactory()
					.setConversionService(ApplicationConversionService.getSharedInstance()))
			.withUserConfiguration(SimulatedAcquirer.class)
			.withPropertyValues("app.acquirer.timeout=5s", "app.acquirer.simulated.slow-answer=3s");

	@Test
	void approvesWithAReferenceForThatPayment() {
		assertThat(authorize(SimulatedAcquirer.APPROVED_CARD))
				.isEqualTo(new AcquirerAnswer.Approved("SIM-" + PAYMENT_ID));
	}

	@Test
	void declinesWithTheReasonOfEachCard() {
		assertThat(authorize(SimulatedAcquirer.DECLINED_CARD))
				.isEqualTo(new AcquirerAnswer.Declined("generic_decline"));
		assertThat(authorize(SimulatedAcquirer.INSUFFICIENT_FUNDS_CARD))
				.isEqualTo(new AcquirerAnswer.Declined("insufficient_funds"));
	}

	@Test
	void aCardItDoesNotKnowIsNeverApproved() {
		assertThat(authorize("4111111111111111")).isEqualTo(new AcquirerAnswer.Declined("unknown_test_card"));
	}

	@Test
	void theSlowCardIsApprovedAfterTheWait() {
		long start = System.nanoTime();

		assertThat(authorize(SimulatedAcquirer.SLOW_CARD)).isInstanceOf(AcquirerAnswer.Approved.class);

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(SLOW_ANSWER);
	}

	@Test
	void theSilentCardGivesNoAnswerOnceTheTimeoutIsOver() {
		long start = System.nanoTime();

		assertThat(authorize(SimulatedAcquirer.NO_ANSWER_CARD)).isEqualTo(new AcquirerAnswer.NoAnswer());

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(TIMEOUT);
	}

	@Test
	void aSlowAnswerMustArriveBeforeTheTimeout() {
		assertThatIllegalArgumentException().isThrownBy(() -> new SimulatedAcquirer(TIMEOUT, TIMEOUT));
	}

	@Test
	void theRequestNeverPrintsTheFullCardNumber() {
		assertThat(new AuthorizationRequest(PAYMENT_ID, 10000, "EUR", SimulatedAcquirer.APPROVED_CARD).toString())
				.contains("****4242")
				.doesNotContain(SimulatedAcquirer.APPROVED_CARD);
	}

	@Test
	void existsOnlyWhenTheConfigurationNamesIt() {
		app.withPropertyValues("app.acquirer.provider=simulated")
				.run(context -> assertThat(context).hasSingleBean(Acquirer.class));

		app.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Acquirer.class));
		app.withPropertyValues("app.acquirer.provider=some-bank-sandbox")
				.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(Acquirer.class));
	}

	private AcquirerAnswer authorize(String cardNumber) {
		return acquirer.authorize(new AuthorizationRequest(PAYMENT_ID, 10000, "EUR", cardNumber));
	}

}
