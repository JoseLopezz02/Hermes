package com.gateway.acquirer;

import java.util.List;
import java.util.ListResourceBundle;
import java.util.concurrent.CopyOnWriteArrayList;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CancelRequest;
import com.gateway.acquirer.application.CaptureRequest;
import com.gateway.acquirer.application.ChallengeCompletion;
import com.gateway.acquirer.application.RefundRequest;

public class FakeAcquirer implements Acquirer {

	private final List<AuthorizationRequest> requests = new CopyOnWriteArrayList<>();
	private final List<CaptureRequest> captures = new CopyOnWriteArrayList<>();
	private final List<CancelRequest> cancels = new CopyOnWriteArrayList<>();
	private final List<RefundRequest> refunds = new CopyOnWriteArrayList<>();
	private final List<ChallengeCompletion> completions = new CopyOnWriteArrayList<>();
	private volatile AcquirerAnswer answer = new AcquirerAnswer.Approved("bank-reference");
	private volatile AcquirerAnswer answerAfterChallenge = new AcquirerAnswer.Approved("bank-reference");

	@Override
	public AcquirerAnswer authorize(AuthorizationRequest request) {
		requests.add(request);
		return answer;
	}

	@Override
	public AcquirerAnswer authorizeAfterChallenge(ChallengeCompletion request) {
		completions.add(request);
		return answerAfterChallenge;
	}

	@Override
	public AcquirerAnswer capture(CaptureRequest request) {
		captures.add(request);
		return answer;
	}

	@Override
	public AcquirerAnswer cancel(CancelRequest request) {
		cancels.add(request);
		return answer;
	}

	@Override
	public AcquirerAnswer refund(RefundRequest refundRequest) {
		refunds.add(refundRequest);
		return answer;
	}

	/**
	 * Forgets earlier requests and gives this answer from now on, to every operation but the authorization
	 * after a challenge, which approves again until {@link #willAnswerAfterChallenge} says otherwise.
	 */
	public void willAnswer(AcquirerAnswer answer) {
		requests.clear();
		captures.clear();
		cancels.clear();
		refunds.clear();
		completions.clear();
		this.answer = answer;
		this.answerAfterChallenge = new AcquirerAnswer.Approved("bank-reference");
	}

	/** The answer to the authorization after a challenge. Call it after {@link #willAnswer}, which resets it. */
	public void willAnswerAfterChallenge(AcquirerAnswer answer) {
		this.answerAfterChallenge = answer;
	}

	public List<ChallengeCompletion> completions() {
		return List.copyOf(completions);
	}

	public List<AuthorizationRequest> requests() {
		return List.copyOf(requests);
	}

	public List<CaptureRequest> captures() {
		return List.copyOf(captures);
	}

	public List<CancelRequest> cancels() {
		return List.copyOf(cancels);
	}

	public List<RefundRequest> refunds(){ return List.copyOf(refunds);}

}
