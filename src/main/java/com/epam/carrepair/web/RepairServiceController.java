package com.epam.carrepair.web;

import java.util.Set;

import com.epam.carrepair.service.RepairServiceCatalogService;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.RepairServiceCreateRequest;
import com.epam.carrepair.service.dto.RepairServiceResponse;
import com.epam.carrepair.service.dto.RepairServiceUpdateRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/services")
@RequiredArgsConstructor
@Tag(name = "Services", description = "The service price list: jobs at a flat price per job (ADMIN writes; ADMIN and "
		+ "MECHANIC read)")
public class RepairServiceController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> SORT_FIELDS = Set.of("id", "code", "name", "standardHours", "price", "active");
	private static final Sort DEFAULT_SORT = Sort.by("code");

	private final RepairServiceCatalogService catalog;

	@PostMapping
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a service", description = "The price is a flat price per job, not per hour, with at "
			+ "most two decimals. standardHours is informational only and never enters pricing. The code is stored "
			+ "upper-case and is unique. The new entry is active.")
	@ApiResponse(responseCode = "201", description = "Service created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The code is already used", content = @Content(mediaType = PROBLEM_JSON))
	public RepairServiceResponse create(@Valid @RequestBody RepairServiceCreateRequest request) {
		return catalog.create(request);
	}

	@GetMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "List services", description = "Paged. active=true or active=false filters by status; without "
			+ "it, inactive entries are listed too (they stay readable but cannot be added to new work order lines). "
			+ "Sort by id, code, name, standardHours, price or active (default code). price is a flat price per job; "
			+ "standardHours is informational.")
	@ApiResponse(responseCode = "200", description = "A page of services")
	@ApiResponse(responseCode = "400", description = "Invalid paging or filter parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a CUSTOMER", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<RepairServiceResponse> list(@RequestParam(required = false) Boolean active,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
			@RequestParam(required = false) String sort) {
		return catalog.list(active, PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Get a service", description = "Inactive entries are returned too. price is a flat price per "
			+ "job; standardHours is informational.")
	@ApiResponse(responseCode = "200", description = "The service")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a CUSTOMER", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown service", content = @Content(mediaType = PROBLEM_JSON))
	public RepairServiceResponse get(@PathVariable Long id) {
		return catalog.get(id);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Update a service", description = "Replaces every field. active=false retires the entry: it "
			+ "stays readable and existing work order lines keep the price they were created with.")
	@ApiResponse(responseCode = "200", description = "Service updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown service", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The code is already used by another service",
			content = @Content(mediaType = PROBLEM_JSON))
	public RepairServiceResponse update(@PathVariable Long id, @Valid @RequestBody RepairServiceUpdateRequest request) {
		return catalog.update(id, request);
	}

	@DeleteMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete a service", description = "Only possible while no work order line was created from the "
			+ "service; otherwise 409 and the entry should be deactivated instead.")
	@ApiResponse(responseCode = "204", description = "Service deleted")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown service", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Work order lines refer to the service",
			content = @Content(mediaType = PROBLEM_JSON))
	public void delete(@PathVariable Long id) {
		catalog.delete(id);
	}

}
