package com.gateway.acquirer;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.gateway.acquirer.application.Acquirer;
import com.gateway.acquirer.application.AcquirerAnswer;
import com.gateway.acquirer.application.AuthorizationRequest;
import com.gateway.acquirer.application.CaptureRequest;

public class FakeAcquirer implements Acquirer {

	private final List<AuthorizationRequest> requests = new CopyOnWriteArrayList<>();
	private final List<CaptureRequest> captures = new CopyOnWriteArrayList<>();
	private volatile AcquirerAnswer answer = new AcquirerAnswer.Approved("bank-reference");

	@Override
	public AcquirerAnswer authorize(AuthorizationRequest request) {
		requests.add(request);
		return answer;
	}

	@Override
	public AcquirerAnswer capture(CaptureRequest request) {
		captures.add(request);
		return answer;
	}

	/** Forgets earlier requests and gives this answer from now on, to every operation. */
	public void willAnswer(AcquirerAnswer answer) {
		requests.clear();
		captures.clear();
		this.answer = answer;
	}

	public List<AuthorizationRequest> requests() {
		return List.copyOf(requests);
	}

	public List<CaptureRequest> captures() {
		return List.copyOf(captures);
	}

}
