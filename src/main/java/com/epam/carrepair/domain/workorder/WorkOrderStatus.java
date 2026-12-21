package com.epam.carrepair.domain.workorder;

/**
 * Lifecycle statuses of a work order: Appointment, WorkOrder, InProgress, OnHold, Ready, Paid, Closed, Cancelled.
 */
public enum WorkOrderStatus {

	APPOINTMENT,
	WORK_ORDER,
	IN_PROGRESS,
	ON_HOLD,
	READY,
	PAID,
	CLOSED,
	CANCELLED;

	/**
	 * Closed and Cancelled orders can never change status again.
	 */
	public boolean isTerminal() {
		return this == CLOSED || this == CANCELLED;
	}

}
