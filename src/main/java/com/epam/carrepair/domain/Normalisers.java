package com.epam.carrepair.domain;

import java.util.Locale;

/**
 * Canonical forms for the identifiers that are searched by prefix: phone numbers, VINs and license plates.
 * Stored values are always normalised, so b-tree indexes on the columns stay usable. Null stays null; whether a
 * value is required or well-formed is decided by validation, not here.
 */
public final class Normalisers {

	private Normalisers() {
	}

	/**
	 * Removes whitespace, dashes and parentheses; a leading {@code +} is kept. Other characters are left untouched
	 * so that validation can still reject them.
	 */
	public static String phone(String raw) {
		if (raw == null) {
			return null;
		}
		StringBuilder normalised = new StringBuilder(raw.length());
		for (int index = 0; index < raw.length(); index++) {
			char character = raw.charAt(index);
			if (!isPhoneSeparator(character)) {
				normalised.append(character);
			}
		}
		return normalised.toString();
	}

	/** Trims and upper-cases the VIN. */
	public static String vin(String raw) {
		return trimAndUpperCase(raw);
	}

	/** Trims and upper-cases the license plate. */
	public static String licensePlate(String raw) {
		return trimAndUpperCase(raw);
	}

	/**
	 * Trims and upper-cases a price-list code or SKU, so that {@code oil-1} and {@code OIL-1} cannot both exist as
	 * separate entries.
	 */
	public static String catalogCode(String raw) {
		return trimAndUpperCase(raw);
	}

	private static boolean isPhoneSeparator(char character) {
		return Character.isWhitespace(character) || Character.isSpaceChar(character) || character == '-'
				|| character == '(' || character == ')';
	}

	private static String trimAndUpperCase(String raw) {
		return raw == null ? null : raw.strip().toUpperCase(Locale.ROOT);
	}

}
