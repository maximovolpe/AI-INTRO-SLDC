package com.epam.carrepair.entity;

import java.time.Instant;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * One line of the audit log. Entries are insert-only: there are no mutators and Hibernate never issues an update for
 * the entity. It holds no associations on purpose, so an entry stays valid when the audited row or the actor's login
 * is later removed. The action is a plain string because the set of actions belongs to the service layer.
 */
@Entity
@Immutable
@Table(name = "audit_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLogEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "actor_username", nullable = false, length = 100)
	private String actorUsername;

	@Column(name = "actor_account_id")
	private Long actorAccountId;

	@Column(name = "occurred_at", nullable = false)
	private Instant occurredAt;

	@Column(name = "entity_type", nullable = false, length = 50)
	private String entityType;

	@Column(name = "entity_id", nullable = false)
	private Long entityId;

	@Column(nullable = false, length = 50)
	private String action;

	@Column(name = "old_value", length = 2000)
	private String oldValue;

	@Column(name = "new_value", length = 2000)
	private String newValue;

	@Column(length = 1000)
	private String reason;

	public AuditLogEntry(String actorUsername, Long actorAccountId, Instant occurredAt, String entityType,
			Long entityId, String action, String oldValue, String newValue, String reason) {
		this.actorUsername = Objects.requireNonNull(actorUsername, "actorUsername");
		this.actorAccountId = actorAccountId;
		this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
		this.entityType = Objects.requireNonNull(entityType, "entityType");
		this.entityId = Objects.requireNonNull(entityId, "entityId");
		this.action = Objects.requireNonNull(action, "action");
		this.oldValue = oldValue;
		this.newValue = newValue;
		this.reason = reason;
	}

}
