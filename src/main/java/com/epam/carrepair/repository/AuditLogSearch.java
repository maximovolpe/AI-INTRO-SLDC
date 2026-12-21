package com.epam.carrepair.repository;

import java.time.Instant;

import com.epam.carrepair.entity.AuditLogEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The read-only filter query behind the audit endpoint, implemented by {@code AuditLogSearchImpl}. It is a separate
 * fragment because optional filters are built with the Criteria API: a JPQL {@code :param is null or ...} comparison
 * cannot bind a {@code null} timestamp or string on PostgreSQL.
 */
public interface AuditLogSearch {

	/**
	 * Entries that match every filter that is not {@code null}.
	 *
	 * @param entityType    exact entity type
	 * @param entityId      exact entity id
	 * @param actorUsername exact username of the actor
	 * @param from          earliest {@code occurredAt}, inclusive
	 * @param to            latest {@code occurredAt}, inclusive
	 * @param pageable      page and sort; every sort property must be a property of {@code AuditLogEntry}
	 */
	Page<AuditLogEntry> search(String entityType, Long entityId, String actorUsername, Instant from, Instant to,
			Pageable pageable);

}
