package com.epam.carrepair.web;

import java.util.List;

import com.epam.carrepair.service.dto.AllowedTransitionResponse;
import com.epam.carrepair.service.dto.TransitionRequestDto;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.workorder.TransitionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/work-orders/{id}")
@RequiredArgsConstructor
@Tag(name = "Work order transitions", description = "The work order lifecycle: Appointment, WorkOrder, InProgress, "
		+ "OnHold, Ready, Paid, Closed and Cancelled, with rollbacks. One endpoint moves an order along any edge of the state "
		+ "machine (forward, cancel, hold, resume, rollback); a second lists the moves open to the caller. Every move is "
		+ "audited.")
public class TransitionController {

	private static final String PROBLEM_JSON = "application/problem+json";

	private final TransitionService transitionService;

	@PostMapping("/transitions")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Move a work order to another status", description = "Moves the order from its current status to "
			+ "'to'. Forward moves, cancellation, hold and resume and rollbacks all use this endpoint. An ADMIN may take every "
			+ "edge; an assigned MECHANIC only WorkOrder to InProgress, InProgress to Ready, InProgress to OnHold and OnHold "
			+ "to InProgress. Opening (Appointment to WorkOrder) needs an active mechanic and a complaint, Ready to Paid a "
			+ "zero outstanding balance (an overpaid order is refused too), cancellation (from Appointment or WorkOrder) a "
			+ "reason and no recorded payment, and a rollback (one step back, ADMIN only) a reason. Checked in this order: "
			+ "the edge exists (409), the role may take it (403), the reason is present (400), the data guard holds (409). "
			+ "The order is locked while it is judged, so a payment or line item change cannot slip in between. One audit "
			+ "entry is written per move (STATUS_CHANGE, STATUS_CANCEL or STATUS_ROLLBACK, with the old and new status and "
			+ "the reason); a failed audit write undoes the move. The answer is the order as it is afterwards.")
	@ApiResponse(responseCode = "200", description = "The order after the move")
	@ApiResponse(responseCode = "400", description = "Missing or unknown target status, a reason that is required but "
			+ "missing, or a reason longer than 1000 characters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "A CUSTOMER, a MECHANIC on an order that is not assigned to them (the "
			+ "same answer for an unknown order), or a role that may not take this edge",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "No such edge (skipping a status, leaving Closed or Cancelled, "
			+ "moving to the same status), or a data guard failed: balance not zero, payments recorded, no mechanic or "
			+ "complaint", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse transition(@PathVariable Long id, @Valid @RequestBody TransitionRequestDto request) {
		return transitionService.transition(id, request);
	}

	@GetMapping("/allowed-transitions")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC', 'CUSTOMER')")
	@Operation(summary = "List the moves open to the caller", description = "The edges the caller's role may take from the "
			+ "order's current status, in the order of the state machine. Each entry has the target status, the kind "
			+ "(FORWARD, CANCEL, HOLD, RESUME, ROLLBACK), whether a reason is required and, when a data guard fails right now "
			+ "(balance not zero, payments recorded, no mechanic or complaint), a blockedReason; a blocked move would be "
			+ "answered with 409. Computed by the same state machine and facts as the move itself. An ADMIN may ask for any "
			+ "order, a MECHANIC for an assigned one; a CUSTOMER the order was placed under gets an empty list. The set is "
			+ "bounded (13 edges in total), so it is not paged.")
	@ApiResponse(responseCode = "200", description = "The open moves (possibly none)")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "The caller may not see this order (the same answer for an unknown "
			+ "order, except for an ADMIN)", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public List<AllowedTransitionResponse> allowed(@PathVariable Long id) {
		return transitionService.allowed(id);
	}

}
