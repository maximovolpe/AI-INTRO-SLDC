package com.epam.carrepair.service.dto;

/** Shared validation patterns of the price list. */
final class CatalogPatterns {

	static final String CODE = "[A-Za-z0-9._/-]+";

	static final String CODE_MESSAGE = "must contain only letters, digits and . _ / -";

	private CatalogPatterns() {
	}

}
