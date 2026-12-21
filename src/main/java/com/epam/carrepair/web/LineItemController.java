package com.epam.carrepair.web;

import com.epam.carrepair.service.dto.LineItemCreateRequest;
import com.epam.carrepair.service.dto.LineItemUpdateRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.workorder.LineItemService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/work-orders/{id}/line-items")
@RequiredArgsConstructor
@Tag(name = "Line items", description = "Services and parts billed on a work order. ADMIN before the order is Ready, "
		+ "the assigned MECHANIC only while it is InProgress or OnHold. Every call answers with the order detail, so the "
		+ "client gets the new lines and the server-computed total in one response.")
public class LineItemController {

	private static final String PROBLEM_JSON = "application/problem+json";

	private final LineItemService lineItemService;

	@PostMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Add a line item", description = "Adds exactly one of a price-list service (serviceId) or a part "
			+ "(partId). The unit price is snapshotted from the price list (the flat price per job of the service, or the "
			+ "sale price of the part, never the purchase price) and later price-list changes do not touch it. A service "
			+ "quantity counts whole jobs (default 1); a part quantity is above zero with up to two decimals. Only an ADMIN "
			+ "may send unitPrice to override the price; a MECHANIC who does gets 403. The performer defaults to the "
			+ "caller's employee; a MECHANIC may only name themselves. The order total is recomputed on the server and a "
			+ "change of the total is audited as TOTAL_CHANGE.")
	@ApiResponse(responseCode = "201", description = "Line item added; the body is the order with its new total")
	@ApiResponse(responseCode = "400", description = "Invalid fields, for example both or neither of serviceId and partId, "
			+ "or a fractional service quantity", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "The caller may not change this order's lines now (CUSTOMER, another "
			+ "mechanic's order, a MECHANIC outside InProgress/OnHold or sending unitPrice); the same answer for an unknown "
			+ "order", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN), service, part or performer",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is Ready or later, or the service, part or performer is "
			+ "inactive", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse add(@PathVariable Long id, @Valid @RequestBody LineItemCreateRequest request) {
		return lineItemService.add(id, request);
	}

	@PutMapping("/{lineId}")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Change a line item", description = "Replaces the quantity. An omitted unitPrice or performerId "
			+ "keeps the stored value (the snapshot is not re-read from the price list); only an ADMIN may send unitPrice. "
			+ "The service or part of a line cannot change: remove the line and add another. A request that changes "
			+ "nothing changes nothing (no new version, no audit entry).")
	@ApiResponse(responseCode = "200", description = "Line item changed; the body is the order with its recomputed total")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "The caller may not change this order's lines now",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN), line item of this order or performer",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is Ready or later, or the performer is inactive",
			content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse update(@PathVariable Long id, @PathVariable Long lineId,
			@Valid @RequestBody LineItemUpdateRequest request) {
		return lineItemService.update(id, lineId, request);
	}

	@DeleteMapping("/{lineId}")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Remove a line item", description = "Removes the line and recomputes the total. A line id that "
			+ "belongs to another order is 404. Answers with the order so the client has the new total.")
	@ApiResponse(responseCode = "200", description = "Line item removed; the body is the order with its recomputed total")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "The caller may not change this order's lines now",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN) or line item of this order",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is Ready or later", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse delete(@PathVariable Long id, @PathVariable Long lineId) {
		return lineItemService.delete(id, lineId);
	}

}
