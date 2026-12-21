package com.epam.carrepair.service.audit;

/**
 * What happened to an audited row. The names are what is stored in {@code audit_log.action}, so they are part of the
 * data contract: add constants, never rename or reuse one.
 */
public enum AuditAction {

	/** A forward status edge of a work order. */
	STATUS_CHANGE,

	/** A work order was cancelled (a reason is mandatory). */
	STATUS_CANCEL,

	/** An administrator rolled a work order back one step (a reason is mandatory). */
	STATUS_ROLLBACK,

	/** The total of a work order changed (line item added, updated or removed). */
	TOTAL_CHANGE,

	PAYMENT_RECORDED,

	PAYMENT_UPDATED,

	PAYMENT_DELETED

}
