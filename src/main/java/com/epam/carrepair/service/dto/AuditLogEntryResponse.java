package com.epam.carrepair.service.dto;

import java.time.Instant;

/**
 * One audit log entry as an administrator sees it.
 *
 * @param actorUsername  the login that made the change, as it was when the entry was written
 * @param actorAccountId the id of that account, {@code null} when it was not known
 * @param entityType     what was changed, for example {@code WORK_ORDER}
 * @param action         what happened, for example {@code STATUS_CHANGE}
 * @param oldValue       plain-text value before the change, {@code null} when there was none
 * @param newValue       plain-text value after the change, {@code null} when there is none
 * @param reason         the reason given by the user, {@code null} when there was none
 */
public record AuditLogEntryResponse(Long id, String actorUsername, Long actorAccountId, Instant occurredAt,
		String entityType, Long entityId, String action, String oldValue, String newValue, String reason) {
}
