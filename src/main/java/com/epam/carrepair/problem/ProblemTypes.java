package com.epam.carrepair.problem;

import org.springframework.http.HttpStatusCode;

/**
 * The problem {@code type} URNs of the API. Clients branch on these values, so they are never reworded.
 */
public final class ProblemTypes {

	private static final String PREFIX = "urn:car-repair:problem:";

	public static final String VALIDATION_ERROR = PREFIX + "validation-error";
	public static final String MALFORMED_REQUEST = PREFIX + "malformed-request";
	public static final String BAD_REQUEST = PREFIX + "bad-request";
	public static final String UNAUTHENTICATED = PREFIX + "unauthenticated";
	public static final String ACCESS_DENIED = PREFIX + "access-denied";
	public static final String NOT_FOUND = PREFIX + "not-found";
	public static final String METHOD_NOT_ALLOWED = PREFIX + "method-not-allowed";
	public static final String NOT_ACCEPTABLE = PREFIX + "not-acceptable";
	public static final String UNSUPPORTED_MEDIA_TYPE = PREFIX + "unsupported-media-type";
	public static final String PAYLOAD_TOO_LARGE = PREFIX + "payload-too-large";
	public static final String ILLEGAL_TRANSITION = PREFIX + "illegal-transition";
	public static final String TRANSITION_FORBIDDEN = PREFIX + "transition-forbidden";
	public static final String MISSING_REASON = PREFIX + "missing-reason";
	public static final String PRECONDITION_FAILED = PREFIX + "precondition-failed";
	public static final String DATA_CONFLICT = PREFIX + "data-conflict";
	public static final String CONCURRENT_MODIFICATION = PREFIX + "concurrent-modification";
	public static final String INTERNAL_ERROR = PREFIX + "internal-error";

	private ProblemTypes() {
	}

	/**
	 * Type for problems that Spring MVC raises itself (unsupported method, missing parameter, ...): derived from the
	 * status so that those responses are still URNs of this API instead of {@code about:blank}.
	 */
	public static String forStatus(HttpStatusCode status) {
		return switch (status.value()) {
			case 400 -> BAD_REQUEST;
			case 401 -> UNAUTHENTICATED;
			case 403 -> ACCESS_DENIED;
			case 404 -> NOT_FOUND;
			case 405 -> METHOD_NOT_ALLOWED;
			case 406 -> NOT_ACCEPTABLE;
			case 413 -> PAYLOAD_TOO_LARGE;
			case 415 -> UNSUPPORTED_MEDIA_TYPE;
			default -> status.is4xxClientError() ? BAD_REQUEST : INTERNAL_ERROR;
		};
	}

}
