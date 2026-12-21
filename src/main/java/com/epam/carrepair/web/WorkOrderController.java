package com.epam.carrepair.web;

import java.time.Instant;

import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.WorkOrderCreateRequest;
import com.epam.carrepair.service.dto.WorkOrderDetailResponse;
import com.epam.carrepair.service.dto.WorkOrderFilter;
import com.epam.carrepair.service.dto.WorkOrderResponse;
import com.epam.carrepair.service.dto.WorkOrderUpdateRequest;
import com.epam.carrepair.service.workorder.WorkOrderQueryService;
import com.epam.carrepair.service.workorder.WorkOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/work-orders")
@RequiredArgsConstructor
@Tag(name = "Work orders", description = "Work orders: ADMIN creates and edits, the assigned MECHANIC and the customer "
		+ "the order was placed under can read")
public class WorkOrderController {

	private static final String PROBLEM_JSON = "application/problem+json";

	private final WorkOrderService workOrderService;
	private final WorkOrderQueryService queryService;

	@PostMapping
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a work order", description = "Creates an Appointment with a total of 0.00. The customer "
			+ "must be active and the vehicle active and currently owned by that customer; neither can be changed "
			+ "afterwards. The complaint and the mechanic are optional at this stage (a mechanic must be an active "
			+ "mechanic); the intake date defaults to now. The responsible advisor is the caller's employee.")
	@ApiResponse(responseCode = "201", description = "Work order created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer, vehicle or mechanic", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Customer or vehicle is deleted, the vehicle belongs to another "
			+ "customer, or the employee is not an active mechanic", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse create(@Valid @RequestBody WorkOrderCreateRequest request) {
		return workOrderService.create(request);
	}

	@GetMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC', 'CUSTOMER')")
	@Operation(summary = "List work orders", description = "Paged, newest intake first. The list is limited to what the "
			+ "caller may see: an ADMIN sees every order, a MECHANIC only the orders assigned to them, a CUSTOMER only the "
			+ "orders placed under them (whoever owns the vehicle today), in the variant without diagnostic notes. The "
			+ "filters are optional and combine with AND, and they can only narrow that scope: a mechanicId other than "
			+ "the caller's (for a MECHANIC) or a customerId other than the caller's (for a CUSTOMER) gives an empty page. "
			+ "status is a work order status (for example IN_PROGRESS); from and to are ISO-8601 instants (for example "
			+ "2026-12-17T10:00:00Z) bounding the intake date, both inclusive, and from after to is a 400. "
			+ WorkOrderPaging.SORT_DESCRIPTION + " Orders of soft-deleted customers and vehicles are included.")
	@ApiResponse(responseCode = "200", description = "A page of work orders")
	@ApiResponse(responseCode = "400", description = "Invalid filter, paging or sort parameters",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<WorkOrderResponse> list(@RequestParam(required = false) WorkOrderStatus status,
			@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
			@RequestParam(required = false) @Positive Long mechanicId,
			@RequestParam(required = false) @Positive Long vehicleId,
			@RequestParam(required = false) @Positive Long customerId, @RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new InvalidFilterException("from", "from must not be after to");
		}
		return queryService.list(new WorkOrderFilter(status, from, to, mechanicId, vehicleId, customerId),
				WorkOrderPaging.of(page, size, sort));
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC', 'CUSTOMER')")
	@Operation(summary = "Get a work order", description = "The detail lists the line items (oldest first, each with its "
			+ "snapshotted unit price and line total) and the outstanding balance; the list endpoints carry neither. "
			+ "An ADMIN gets any order, also when its customer or vehicle was "
			+ "soft-deleted. A MECHANIC gets only an order assigned to them (with the customer's name, the vehicle "
			+ "summary and the diagnostic notes). A CUSTOMER gets only an order placed under them, whoever owns the "
			+ "vehicle today, in a variant without diagnostic notes. For any order the caller may not see, including an "
			+ "unknown id, a MECHANIC or CUSTOMER gets the same 403, so the answer does not reveal whether it exists.")
	@ApiResponse(responseCode = "200", description = "The work order")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "The caller may not see this order", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown work order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse get(@PathVariable Long id) {
		return workOrderService.get(id);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Update a work order", description = "Replaces the complaint and the assigned mechanic, until the "
			+ "order is Ready. The customer and the vehicle cannot be changed; values sent for them are ignored. An order "
			+ "that has left Appointment must keep a complaint and a mechanic.")
	@ApiResponse(responseCode = "200", description = "Work order updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown work order or mechanic", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is Ready or later, would lose its complaint or mechanic "
			+ "after Appointment, or the employee is not an active mechanic", content = @Content(mediaType = PROBLEM_JSON))
	public WorkOrderDetailResponse update(@PathVariable Long id, @Valid @RequestBody WorkOrderUpdateRequest request) {
		return workOrderService.update(id, request);
	}

}
