package com.epam.carrepair.web;

import java.util.Set;

import com.epam.carrepair.service.PartCatalogService;
import com.epam.carrepair.service.dto.AdminPartResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.PartCreateRequest;
import com.epam.carrepair.service.dto.PartResponse;
import com.epam.carrepair.service.dto.PartUpdateRequest;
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
@RequestMapping("/api/parts")
@RequiredArgsConstructor
@Tag(name = "Parts", description = "The parts price list (ADMIN writes and sees purchase prices; MECHANIC reads "
		+ "without them)")
public class PartController {

	private static final String PROBLEM_JSON = "application/problem+json";
	// purchasePrice is deliberately not sortable: ordering by it would reveal it to a MECHANIC.
	private static final Set<String> SORT_FIELDS = Set.of("id", "sku", "name", "salePrice", "active");
	private static final Sort DEFAULT_SORT = Sort.by("sku");

	private final PartCatalogService catalog;

	@PostMapping
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a part", description = "Both prices have at most two decimals. The purchase price is "
			+ "never charged and is visible to ADMIN only; work order lines snapshot the sale price. The SKU is stored "
			+ "upper-case and is unique. The new entry is active.")
	@ApiResponse(responseCode = "201", description = "Part created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The SKU is already used", content = @Content(mediaType = PROBLEM_JSON))
	public AdminPartResponse create(@Valid @RequestBody PartCreateRequest request) {
		return catalog.create(request);
	}

	@GetMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "List parts", description = "Paged. active=true or active=false filters by status; without it, "
			+ "inactive entries are listed too (they stay readable but cannot be added to new work order lines). An "
			+ "ADMIN gets purchasePrice and salePrice; a MECHANIC gets items without a purchasePrice field. Sort by id, "
			+ "sku, name, salePrice or active (default sku).")
	@ApiResponse(responseCode = "200", description = "A page of parts")
	@ApiResponse(responseCode = "400", description = "Invalid paging or filter parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a CUSTOMER", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<PartResponse> list(@RequestParam(required = false) Boolean active,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
			@RequestParam(required = false) String sort) {
		return catalog.list(active, PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN', 'MECHANIC')")
	@Operation(summary = "Get a part", description = "Inactive entries are returned too. An ADMIN gets the purchase "
			+ "price; for a MECHANIC the purchasePrice field is not part of the response.")
	@ApiResponse(responseCode = "200", description = "The part")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a CUSTOMER", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown part", content = @Content(mediaType = PROBLEM_JSON))
	public PartResponse get(@PathVariable Long id) {
		return catalog.get(id);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Update a part", description = "Replaces every field. active=false retires the part: it stays "
			+ "readable and existing work order lines keep the price they were created with.")
	@ApiResponse(responseCode = "200", description = "Part updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown part", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The SKU is already used by another part",
			content = @Content(mediaType = PROBLEM_JSON))
	public AdminPartResponse update(@PathVariable Long id, @Valid @RequestBody PartUpdateRequest request) {
		return catalog.update(id, request);
	}

	@DeleteMapping("/{id}")
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete a part", description = "Only possible while no work order line was created from the "
			+ "part; otherwise 409 and the entry should be deactivated instead.")
	@ApiResponse(responseCode = "204", description = "Part deleted")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown part", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Work order lines refer to the part",
			content = @Content(mediaType = PROBLEM_JSON))
	public void delete(@PathVariable Long id) {
		catalog.delete(id);
	}

}
