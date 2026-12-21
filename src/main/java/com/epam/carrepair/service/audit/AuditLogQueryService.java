package com.epam.carrepair.service.audit;

import java.time.Instant;
import java.util.Locale;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.AuditLogEntry;
import com.epam.carrepair.repository.AuditLogRepository;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.dto.AuditLogEntryResponse;
import com.epam.carrepair.service.dto.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read access to the audit log. Only an ADMIN may read it (the controller enforces it and this service checks the role
 * again). There is deliberately no method that changes or removes an entry.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AuditLogQueryService {

	private final AuditLogRepository auditLog;
	private final CurrentActor actor;

	/**
	 * Entries that match every filter that is given, in the order of the pageable.
	 *
	 * @param entityType exact entity type, compared upper-case
	 * @param entityId   exact entity id
	 * @param actorUsername exact username of the actor
	 * @param from       earliest time, inclusive
	 * @param to         latest time, inclusive
	 */
	public PageResponse<AuditLogEntryResponse> list(String entityType, Long entityId, String actorUsername,
			Instant from, Instant to, Pageable pageable) {
		if (actor.role() != Role.ADMIN) {
			throw new AccessDeniedException("Access is denied");
		}
		String type = entityType == null ? null : entityType.toUpperCase(Locale.ROOT);
		return PageResponse.from(auditLog.search(type, entityId, actorUsername, from, to, withStableTail(pageable)),
				AuditLogQueryService::toResponse);
	}

	/** The id breaks ties (entries written in the same instant), in the direction of the first sort order. */
	private static Pageable withStableTail(Pageable pageable) {
		Sort sort = pageable.getSort();
		if (sort.isUnsorted() || sort.getOrderFor("id") != null) {
			return pageable;
		}
		Sort.Direction direction = sort.iterator().next().getDirection();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.and(Sort.by(direction, "id")));
	}

	private static AuditLogEntryResponse toResponse(AuditLogEntry entry) {
		return new AuditLogEntryResponse(entry.getId(), entry.getActorUsername(), entry.getActorAccountId(),
				entry.getOccurredAt(), entry.getEntityType(), entry.getEntityId(), entry.getAction(),
				entry.getOldValue(), entry.getNewValue(), entry.getReason());
	}

}
