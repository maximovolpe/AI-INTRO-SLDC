package com.epam.carrepair.service;

import lombok.Getter;

/**
 * A request field breaks a rule that Bean Validation on the request record cannot express because it depends on data
 * the service loads, for example "a service line counts whole jobs" (maps to 400 with the field name). The message is
 * safe to show to the client.
 */
@Getter
public class InvalidRequestException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final String field;

	public InvalidRequestException(String field, String message) {
		super(message);
		this.field = field;
	}

}
