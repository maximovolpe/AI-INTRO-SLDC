package com.epam.carrepair.service.workorder;

import java.util.Objects;

import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.dto.DiagnosticNotesRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The diagnostic notes of a work order. Rules kept here:
 * <ul>
 * <li><b>Who.</b> An ADMIN or the MECHANIC assigned to the order; any other mechanic, and every customer, gets the
 * uniform 403 (customers never see the notes at all, Assumption 15). An unknown order is 404 for an ADMIN and the same
 * 403 for anyone else.</li>
 * <li><b>When.</b> In any non-terminal status before Paid ({@link WorkOrderStateMachine#isDiagnosticsEditableBy});
 * Paid, Closed and Cancelled give 409 naming the status.</li>
 * <li><b>What.</b> The text replaces the notes, stripped of surrounding whitespace, at most
 * {@value DiagnosticNotesRequest#MAX_LENGTH} characters (400 on {@code notes} otherwise; checked again here for
 * non-web callers). A blank text or {@code null} clears them. Saving the same text again changes nothing.</li>
 * <li><b>Locking.</b> The order is loaded with its write lock, like every other change of the order, and the order
 * row itself changes, so its version moves.</li>
 * </ul>
 * Notes are not audited: the audit log records status and amount changes only. The text is never logged.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class DiagnosticsService {

	private static final Logger LOG = LoggerFactory.getLogger(DiagnosticsService.class);

	private final WorkOrderService workOrderService;
	private final WorkOrderAccessPolicy policy;
	private final WorkOrderStateMachine stateMachine;
	private final WorkOrderDetailAssembler detail;
	private final WorkOrderRepository workOrders;
	private final CurrentActor actor;

	/** Replaces the diagnostic notes and answers with the order detail (the staff variant, which carries the notes). */
	public WorkOrderDetailResponse updateNotes(Long orderId, DiagnosticNotesRequest request) {
		WorkOrder order = workOrderService.loadForUpdate(orderId);
		policy.assertCanModify(order);
		if (!stateMachine.isDiagnosticsEditableBy(actor.role(), order.getStatus())) {
			throw new ConflictException("Work order " + orderId + " is " + order.getStatus()
					+ "; diagnostic notes can only be changed before it is PAID.");
		}
		String notes = clean(request == null ? null : request.notes());
		if (Objects.equals(notes, order.getDiagnosticNotes())) {
			LOG.debug("Diagnostic notes of work order {} unchanged", orderId);
			return detail.assemble(order);
		}
		order.setDiagnosticNotes(notes);
		// Flushed so a concurrent edit that slipped past the lock fails here, not at commit.
		workOrders.flush();
		LOG.info("Diagnostic notes of work order {} {}", orderId, notes == null ? "cleared" : "updated");
		return detail.assemble(order);
	}

	private static String clean(String notes) {
		if (notes == null || notes.isBlank()) {
			return null;
		}
		String stripped = notes.strip();
		if (stripped.length() > DiagnosticNotesRequest.MAX_LENGTH) {
			throw new InvalidRequestException("notes",
					"The diagnostic notes must be at most " + DiagnosticNotesRequest.MAX_LENGTH + " characters.");
		}
		return stripped;
	}

}
