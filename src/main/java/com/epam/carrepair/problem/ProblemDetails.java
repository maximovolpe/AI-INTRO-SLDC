package com.epam.carrepair.problem;

import java.net.URI;
import java.util.List;

import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/**
 * Builds the RFC 7807 bodies of the API. Shared by the exception handler and the security entry points, so every
 * error response has the same shape: {@code type, title, status, detail, instance, requestId} and, for validation
 * problems, {@code errors[{field, message}]}.
 */
public final class ProblemDetails {

	public static final String REQUEST_ID_PROPERTY = "requestId";
	public static final String ERRORS_PROPERTY = "errors";

	private static final URI BLANK_TYPE = URI.create("about:blank");

	/** Name of the MDC entry that the request-id filter fills; duplicated here because this package is a leaf. */
	private static final String REQUEST_ID_MDC_KEY = "requestId";

	private ProblemDetails() {
	}

	/**
	 * One invalid field of a request.
	 */
	public record FieldViolation(String field, String message) {
	}

	/**
	 * @param instance request path, or {@code null} when it is not known
	 */
	public static ProblemDetail of(HttpStatusCode status, String type, String title, String detail, String instance) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setType(URI.create(type));
		problem.setTitle(title);
		if (instance != null) {
			problem.setInstance(URI.create(instance));
		}
		attachRequestId(problem);
		return problem;
	}

	public static ProblemDetail withErrors(HttpStatusCode status, String type, String title, String detail,
			String instance, List<FieldViolation> errors) {
		ProblemDetail problem = of(status, type, title, detail, instance);
		problem.setProperty(ERRORS_PROPERTY, List.copyOf(errors));
		return problem;
	}

	/**
	 * Completes a problem that was created elsewhere (for example by Spring MVC): replaces the default
	 * {@code about:blank} type, and adds the instance and the request id when they are missing.
	 */
	public static ProblemDetail complete(ProblemDetail problem, String instance) {
		if (problem.getType() == null || BLANK_TYPE.equals(problem.getType())) {
			problem.setType(URI.create(ProblemTypes.forStatus(HttpStatusCode.valueOf(problem.getStatus()))));
		}
		if (problem.getInstance() == null && instance != null) {
			problem.setInstance(URI.create(instance));
		}
		attachRequestId(problem);
		return problem;
	}

	private static void attachRequestId(ProblemDetail problem) {
		String requestId = MDC.get(REQUEST_ID_MDC_KEY);
		if (requestId != null && (problem.getProperties() == null
				|| !problem.getProperties().containsKey(REQUEST_ID_PROPERTY))) {
			problem.setProperty(REQUEST_ID_PROPERTY, requestId);
		}
	}

}
