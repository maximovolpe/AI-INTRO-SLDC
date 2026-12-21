package com.epam.carrepair.web;

/**
 * A combination of filter parameters that no single constraint can reject, for example a date range that ends before
 * it starts (maps to 400 with the field named).
 */
public class InvalidFilterException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final String field;

	public InvalidFilterException(String field, String message) {
		super(message);
		this.field = field;
	}

	public String getField() {
		return field;
	}

}
