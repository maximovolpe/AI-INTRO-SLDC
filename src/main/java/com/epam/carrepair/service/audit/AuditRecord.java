package com.epam.carrepair.service.audit;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What an audit entry says about the change, before the actor and the time are added. The constructor checks the
 * parts a caller controls and fits the free text into the {@code audit_log} columns.
 *
 * <p>A wrong entity type or id is a programming error and throws {@link IllegalArgumentException}, which rolls back
 * the change being audited. Text that is too long is cut instead and ends with {@value #TRUNCATION_MARKER}: refusing
 * a status change because a reason is a few characters too long would be worse than a shortened note, and the marker
 * shows that the stored text is incomplete.
 *
 * <p>{@code oldValue} and {@code newValue} are short plain-text renderings of the audited fact, for example a status
 * name or an amount with two decimals. They must never carry a password, a password hash, a token or a purchase
 * price. {@link #toString()} leaves all free text out so a log line cannot leak it either.
 *
 * @param entityType what was changed, upper case with underscores (for example {@code WORK_ORDER})
 * @param entityId   id of the changed row
 * @param action     what happened
 * @param oldValue   the value before, {@code null} when there was none
 * @param newValue   the value after, {@code null} when there is none
 * @param reason     the reason given by the user, {@code null} or blank means none
 */
public record AuditRecord(String entityType, Long entityId, AuditAction action, String oldValue, String newValue,
		String reason) {

	public static final int MAX_ENTITY_TYPE_LENGTH = 50;
	public static final int MAX_VALUE_LENGTH = 2000;
	public static final int MAX_REASON_LENGTH = 1000;
	public static final String TRUNCATION_MARKER = "...[truncated]";

	private static final Pattern ENTITY_TYPE = Pattern.compile("[A-Z][A-Z0-9_]*");

	public AuditRecord {
		Objects.requireNonNull(entityType, "entityType");
		Objects.requireNonNull(entityId, "entityId");
		Objects.requireNonNull(action, "action");
		if (entityType.length() > MAX_ENTITY_TYPE_LENGTH || !ENTITY_TYPE.matcher(entityType).matches()) {
			throw new IllegalArgumentException(
					"entityType must be 1 to " + MAX_ENTITY_TYPE_LENGTH + " upper-case letters, digits or underscores");
		}
		if (entityId <= 0) {
			throw new IllegalArgumentException("entityId must be positive");
		}
		oldValue = fit(oldValue, MAX_VALUE_LENGTH);
		newValue = fit(newValue, MAX_VALUE_LENGTH);
		reason = fit(reason == null || reason.isBlank() ? null : reason.strip(), MAX_REASON_LENGTH);
	}

	@Override
	public String toString() {
		return "AuditRecord[entityType=" + entityType + ", entityId=" + entityId + ", action=" + action + "]";
	}

	private static String fit(String text, int maxLength) {
		if (text == null || text.length() <= maxLength) {
			return text;
		}
		int end = maxLength - TRUNCATION_MARKER.length();
		// Never cut between the two halves of a surrogate pair: the stored text would be invalid.
		if (Character.isHighSurrogate(text.charAt(end - 1))) {
			end--;
		}
		return text.substring(0, end) + TRUNCATION_MARKER;
	}

}
