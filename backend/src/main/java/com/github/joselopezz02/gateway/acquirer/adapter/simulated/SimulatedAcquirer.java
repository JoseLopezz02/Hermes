package com.github.joselopezz02.gateway.acquirer.adapter.simulated;

import com.github.joselopezz02.gateway.acquirer.application.Acquirer;
import com.github.joselopezz02.gateway.acquirer.application.AcquirerAnswer;
import com.github.joselopezz02.gateway.acquirer.application.AuthorizationRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * A pretend bank. The card number decides the answer, so the same card always does the same thing and a
 * test can repeat any failure.
 *
 * <p>It exists only with {@code app.acquirer.provider: simulated}. Without that line there is no bank,
 * so no environment can approve payments with the pretend one by accident.
 */
@Component
@ConditionalOnProperty(name = "app.acquirer.provider", havingValue = "simulated")
public class SimulatedAcquirer implements Acquirer {

    // These three do the same in Stripe's test mode (docs.stripe.com/testing)
    public static final String APPROVED_CARD = "4242424242424242";
    public static final String DECLINED_CARD = "4000000000000002";
    public static final String INSUFFICIENT_FUNDS_CARD = "4000000000009995";
    // These two are ours: they don't appear on that page
    public static final String SLOW_CARD = "4000000000050007";
    public static final String NO_ANSWER_CARD = "4000000000090003";

    private final Duration timeout;
    private final Duration slowAnswer;

    public SimulatedAcquirer(@Value("${app.acquirer.timeout}") Duration timeout,
                             @Value("${app.acquirer.simulated.slow-answer}") Duration slowAnswer) {

        if (slowAnswer.compareTo(timeout) >= 0) {
            throw new IllegalArgumentException("slow-answer (%s) must be shorter than the timeout (%s): the gateway has stopped waiting by then"
                    .formatted(slowAnswer, timeout));
        }
        this.timeout = timeout;
        this.slowAnswer = slowAnswer;
    }

    @Override
    public AcquirerAnswer authorize(AuthorizationRequest request) {
        return switch (request.cardNumber()) {
            case APPROVED_CARD -> approve(request);
            case DECLINED_CARD -> new AcquirerAnswer.Declined("generic_decline");
            case INSUFFICIENT_FUNDS_CARD -> new AcquirerAnswer.Declined("insufficient_funds");
            case SLOW_CARD -> waitFor(slowAnswer) ? approve(request) : new AcquirerAnswer.NoAnswer();
            case NO_ANSWER_CARD -> {
                waitFor(timeout);
                yield new AcquirerAnswer.NoAnswer();
            }
            default -> new AcquirerAnswer.Declined("unknown_test_card");
        };
    }

    private static AcquirerAnswer approve(AuthorizationRequest request) {
        return new AcquirerAnswer.Approved("SIM-" + request.paymentId());
    }

    /** False when the thread was interrupted (the app is stopping) before the time was over. */
    private static boolean waitFor(Duration duration) {
        try {
            Thread.sleep(duration);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
