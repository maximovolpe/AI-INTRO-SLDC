package com.epam.carrepair.web;

import java.util.Set;

import com.epam.carrepair.service.CustomerService;
import com.epam.carrepair.service.dto.CustomerAccountRequest;
import com.epam.carrepair.service.dto.CustomerAccountResponse;
import com.epam.carrepair.service.dto.CustomerAccountStatusRequest;
import com.epam.carrepair.service.dto.CustomerRequest;
import com.epam.carrepair.service.dto.CustomerResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.WorkOrderResponse;
import com.epam.carrepair.service.workorder.WorkOrderQueryService;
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
@RequestMapping("/api/customers")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Customers", description = "Customers and their logins (ADMIN only; a CUSTOMER may read their own work order history)")
public class CustomerController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> SORT_FIELDS = Set.of("id", "fullName", "phone", "email", "createdAt");
	private static final Sort DEFAULT_SORT = Sort.by("fullName");

	private final CustomerService customerService;
	private final WorkOrderQueryService queryService;

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a customer", description = "The phone is stored without spaces, dashes and "
			+ "parentheses; the email, when given, is stored lower-case.")
	@ApiResponse(responseCode = "201", description = "Customer created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	public CustomerResponse create(@Valid @RequestBody CustomerRequest request) {
		return customerService.create(request);
	}

	@GetMapping
	@Operation(summary = "List customers", description = "Paged; soft-deleted customers are not listed. Sort by id, "
			+ "fullName, phone, email or createdAt (default fullName).")
	@ApiResponse(responseCode = "200", description = "A page of customers")
	@ApiResponse(responseCode = "400", description = "Invalid paging parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<CustomerResponse> list(@RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
		return customerService.list(PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get a customer", description = "Also returns a soft-deleted customer, with deleted=true.")
	@ApiResponse(responseCode = "200", description = "The customer")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer", content = @Content(mediaType = PROBLEM_JSON))
	public CustomerResponse get(@PathVariable Long id) {
		return customerService.get(id);
	}

	@GetMapping("/{id}/work-orders")
	@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
	@Operation(summary = "List the work orders of a customer", description = "The visit history: every order placed under "
			+ "this customer (by the customer the order was placed under), newest intake first, also when the customer or a vehicle was "
			+ "soft-deleted. An ADMIN may ask for any customer; a CUSTOMER only for themselves, and for any other id, "
			+ "including an unknown one, the answer is 403. A CUSTOMER gets the variant without diagnostic notes. "
			+ WorkOrderPaging.SORT_DESCRIPTION)
	@ApiResponse(responseCode = "200", description = "A page of work orders")
	@ApiResponse(responseCode = "400", description = "Invalid paging parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is a MECHANIC, or a CUSTOMER asking for someone else",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<WorkOrderResponse> workOrders(@PathVariable Long id, @RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
		return queryService.listForCustomer(id, WorkOrderPaging.of(page, size, sort));
	}

	@PutMapping("/{id}")
	@Operation(summary = "Update a customer", description = "Replaces the editable fields of a customer that is not deleted.")
	@ApiResponse(responseCode = "200", description = "Customer updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Customer is deleted", content = @Content(mediaType = PROBLEM_JSON))
	public CustomerResponse update(@PathVariable Long id, @Valid @RequestBody CustomerRequest request) {
		return customerService.update(id, request);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete a customer", description = "Soft-delete: the customer and its vehicles are hidden from "
			+ "lists, its login is disabled, and its work orders stay readable. Deleting a customer that is already "
			+ "deleted succeeds and changes nothing. A token that was already issued to the customer stays valid until "
			+ "it expires.")
	@ApiResponse(responseCode = "204", description = "Customer deleted")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer", content = @Content(mediaType = PROBLEM_JSON))
	public void delete(@PathVariable Long id) {
		customerService.delete(id);
	}

	@PostMapping("/{id}/account")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create the login of a customer", description = "For a customer that is not deleted and has "
			+ "no login yet.")
	@ApiResponse(responseCode = "201", description = "Login created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Login exists, username taken or customer deleted",
			content = @Content(mediaType = PROBLEM_JSON))
	public CustomerAccountResponse createAccount(@PathVariable Long id,
			@Valid @RequestBody CustomerAccountRequest request) {
		return customerService.createAccount(id, request);
	}

	@PutMapping("/{id}/account")
	@Operation(summary = "Enable or disable the login of a customer", description = "A disabled login cannot sign in "
			+ "again; tokens that were already issued stay valid until they expire. The login of a deleted customer "
			+ "cannot be enabled.")
	@ApiResponse(responseCode = "200", description = "Login updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown customer or customer without a login",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Customer is deleted", content = @Content(mediaType = PROBLEM_JSON))
	public CustomerAccountResponse setAccountEnabled(@PathVariable Long id,
			@Valid @RequestBody CustomerAccountStatusRequest request) {
		return customerService.setAccountEnabled(id, request.enabled());
	}

}
