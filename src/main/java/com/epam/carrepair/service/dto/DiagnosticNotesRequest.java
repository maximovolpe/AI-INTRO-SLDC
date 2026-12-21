package com.epam.carrepair.service.dto;

import jakarta.validation.constraints.Size;

/**
 * Body of {@code PUT /api/work-orders/{id}/diagnostic-notes}. The text replaces the current notes.
 *
 * @param notes the mechanic's findings, at most {@value #MAX_LENGTH} characters (the column size); {@code null} or a
 *              blank text clears the notes; surrounding whitespace is removed
 */
public record DiagnosticNotesRequest(@Size(max = DiagnosticNotesRequest.MAX_LENGTH) String notes) {

	/** Size of {@code work_order.diagnostic_notes}. */
	public static final int MAX_LENGTH = 4000;

}
