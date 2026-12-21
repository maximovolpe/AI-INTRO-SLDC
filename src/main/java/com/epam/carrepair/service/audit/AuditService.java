package com.epam.carrepair.service.audit;

import java.time.Clock;

import com.epam.carrepair.entity.AuditLogEntry;
import com.epam.carrepair.repository.AuditLogRepository;
import com.epam.carrepair.service.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only place that writes audit entries. Rules kept here:
 * <ul>
 * <li>{@code MANDATORY} propagation: the entry is written inside the transaction of the change it describes and
 * commits or rolls back with it. Calling this outside a transaction fails with
 * {@code IllegalTransactionStateException} instead of writing an entry that could outlive a failed change, and a
 * failed audit write rolls the change back.</li>
 * <li>The actor comes from {@link CurrentActor} and the time from the {@link Clock} bean; callers cannot pass either,
 * so an entry cannot be attributed to someone else or back-dated.</li>
 * <li>Entries are insert-only: this class and the repository offer no update or delete.</li>
 * </ul>
 *
 * <p>How callers build the values: {@code oldValue} and {@code newValue} are short plain text built by the caller from
 * the audited fact only, for example the status name ({@code READY}) or an amount rendered with two decimals
 * ({@code 119.29}); a payment can use {@code amount=50.00}. Never pass a whole entity, a request object or anything
 * produced by {@code toString()} of one: the audit log is readable in full by every administrator and never expires,
 * so passwords, password hashes, tokens and purchase prices must not enter it. {@link AuditRecord} cuts text that does
 * not fit the columns.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor
public class AuditService {

	private static final Logger LOG = LoggerFactory.getLogger(AuditService.class);

	/**
	 * The entity type of every audit entry about a work order (status, total and payment changes); the audit endpoint
	 * filters on exactly the stored string.
	 */
	public static final String WORK_ORDER = "WORK_ORDER";

	private final AuditLogRepository auditLog;
	private final CurrentActor actor;
	private final Clock clock;

	/**
	 * @param entityType what was changed, for example {@code WORK_ORDER}
	 * @param entityId   id of the changed row
	 * @param action     what happened
	 * @param oldValue   plain-text value before the change, {@code null} when there was none
	 * @param newValue   plain-text value after the change, {@code null} when there is none
	 * @param reason     the reason given by the user, {@code null} when there is none
	 * @throws IllegalArgumentException if the entity type or id is not valid
	 */
	public void record(String entityType, Long entityId, AuditAction action, String oldValue, String newValue,
			String reason) {
		AuditRecord record = new AuditRecord(entityType, entityId, action, oldValue, newValue, reason);
		AuditLogEntry entry = new AuditLogEntry(actor.username(), actor.accountId(), clock.instant(),
				record.entityType(), record.entityId(), record.action().name(), record.oldValue(), record.newValue(),
				record.reason());
		// Saved with an immediate insert (identity key), so a constraint failure surfaces inside the audited change.
		auditLog.save(entry);
		LOG.debug("Audit entry recorded: {}", record);
	}

}
