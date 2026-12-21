package com.epam.carrepair.web;

import java.time.Instant;
import java.util.Set;

import com.epam.carrepair.service.audit.AuditLogQueryService;
import com.epam.carrepair.service.dto.AuditLogEntryResponse;
import com.epam.carrepair.service.dto.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only: entries are written by the services that make the audited change and can never be changed or removed
 * through the API.
 */
@RestController
@RequestMapping("/api/audit-log")
@RequiredArgsConstructor
@Tag(name = "Audit log", description = "Who changed the status or an amount of a work order, and when (ADMIN, read-only)")
public class AuditLogController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> SORT_FIELDS = Set.of("id", "occurredAt", "entityType", "entityId", "action",
			"actorUsername");
	private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "occurredAt");

	private final AuditLogQueryService auditLog;

	@GetMapping
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "List audit log entries", description = "Paged, newest first by default. Every filter is "
			+ "optional and they combine with AND. entityType is an exact match, case-insensitive (for example "
			+ "WORK_ORDER); actor is the exact username; from and to are ISO-8601 instants (for example "
			+ "2026-12-17T10:00:00Z) and both bounds are inclusive. from after to is a 400. Sort by id, occurredAt, "
			+ "entityType, entityId, action or actorUsername (default occurredAt,desc). Entries cannot be changed or "
			+ "deleted.")
	@ApiResponse(responseCode = "200", description = "A page of audit log entries")
	@ApiResponse(responseCode = "400", description = "Invalid filter, paging or sort parameters",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<AuditLogEntryResponse> list(
			@RequestParam(required = false)
			@Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{0,49}",
					message = "must be 1 to 50 letters, digits or underscores and start with a letter") String entityType,
			@RequestParam(required = false) @Positive Long entityId,
			@RequestParam(required = false) @Size(min = 1, max = 100) String actor,
			@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
			@RequestParam(required = false) String sort) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new InvalidFilterException("from", "from must not be after to");
		}
		return auditLog.list(entityType, entityId, actor, from, to,
				PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

}
