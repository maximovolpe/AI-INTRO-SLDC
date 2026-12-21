package com.epam.carrepair.web;

/**
 * A paging parameter ({@code page}, {@code size}, {@code sort}) is not acceptable (maps to 400 with the field named).
 */
public class InvalidPagingException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final String field;

	public InvalidPagingException(String field, String message) {
		super(message);
		this.field = field;
	}

	public String getField() {
		return field;
	}

}
