package com.epam.carrepair.repository;

import java.util.Optional;

import com.epam.carrepair.entity.AuditLogEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * Insert-only access to the audit log. It deliberately extends the marker {@link Repository} instead of
 * {@code JpaRepository} (and not {@code JpaSpecificationExecutor}, which has a delete method), so no delete or bulk
 * update is exposed. The filter query of the audit endpoint comes from the read-only {@link AuditLogSearch} fragment.
 */
public interface AuditLogRepository extends Repository<AuditLogEntry, Long>, AuditLogSearch {

	<S extends AuditLogEntry> S save(S entry);

	Optional<AuditLogEntry> findById(Long id);

	Page<AuditLogEntry> findAll(Pageable pageable);

	/** The history of one audited row; sort by {@code occurredAt} through the pageable. */
	Page<AuditLogEntry> findByEntityTypeAndEntityId(String entityType, Long entityId, Pageable pageable);

	long count();

}
