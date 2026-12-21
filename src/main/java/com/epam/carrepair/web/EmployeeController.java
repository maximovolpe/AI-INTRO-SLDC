package com.epam.carrepair.web;

import java.util.Set;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.service.EmployeeService;
import com.epam.carrepair.service.dto.EmployeeAccountRequest;
import com.epam.carrepair.service.dto.EmployeeAccountResponse;
import com.epam.carrepair.service.dto.EmployeeAccountStatusRequest;
import com.epam.carrepair.service.dto.EmployeeCreateRequest;
import com.epam.carrepair.service.dto.EmployeeResponse;
import com.epam.carrepair.service.dto.EmployeeUpdateRequest;
import com.epam.carrepair.service.dto.PageResponse;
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
@RequestMapping("/api/employees")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Employees", description = "Staff members and their logins (ADMIN only)")
public class EmployeeController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> SORT_FIELDS = Set.of("id", "fullName", "role", "hourlyRate", "active");
	private static final Sort DEFAULT_SORT = Sort.by("fullName");

	private final EmployeeService employeeService;

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create an employee", description = "Creates an ADMIN or MECHANIC employee, optionally "
			+ "together with a login (username and a password of at least 8 characters).")
	@ApiResponse(responseCode = "201", description = "Employee created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Username already taken", content = @Content(mediaType = PROBLEM_JSON))
	public EmployeeResponse create(@Valid @RequestBody EmployeeCreateRequest request) {
		return employeeService.create(request);
	}

	@GetMapping
	@Operation(summary = "List employees", description = "Paged, optionally filtered by role and active flag. "
			+ "Sort by id, fullName, role, hourlyRate or active (default fullName).")
	@ApiResponse(responseCode = "200", description = "A page of employees")
	@ApiResponse(responseCode = "400", description = "Invalid paging or filter parameters",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<EmployeeResponse> list(@RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort,
			@RequestParam(required = false) Role role, @RequestParam(required = false) Boolean active) {
		return employeeService.list(role, active, PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

	@GetMapping("/{id}")
	@Operation(summary = "Get an employee")
	@ApiResponse(responseCode = "200", description = "The employee")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown employee", content = @Content(mediaType = PROBLEM_JSON))
	public EmployeeResponse get(@PathVariable Long id) {
		return employeeService.get(id);
	}

	@PutMapping("/{id}")
	@Operation(summary = "Update an employee", description = "Replaces the editable fields. Setting active=false also "
			+ "disables the login; the last enabled administrator cannot be demoted or deactivated. Tokens that were "
			+ "already issued stay valid until they expire.")
	@ApiResponse(responseCode = "200", description = "Employee updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown employee", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Would remove the last enabled administrator",
			content = @Content(mediaType = PROBLEM_JSON))
	public EmployeeResponse update(@PathVariable Long id, @Valid @RequestBody EmployeeUpdateRequest request) {
		return employeeService.update(id, request);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Delete an employee", description = "Only an employee that nothing refers to can be deleted; "
			+ "its login is deleted with it. Use active=false to retire an employee that has history.")
	@ApiResponse(responseCode = "204", description = "Employee deleted")
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown employee", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Employee is referenced or is the last enabled administrator",
			content = @Content(mediaType = PROBLEM_JSON))
	public void delete(@PathVariable Long id) {
		employeeService.delete(id);
	}

	@PostMapping("/{id}/account")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create the login of an employee", description = "For an active employee that has no login yet.")
	@ApiResponse(responseCode = "201", description = "Login created")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown employee", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Login exists, username taken or employee inactive",
			content = @Content(mediaType = PROBLEM_JSON))
	public EmployeeAccountResponse createAccount(@PathVariable Long id,
			@Valid @RequestBody EmployeeAccountRequest request) {
		return employeeService.createAccount(id, request);
	}

	@PutMapping("/{id}/account")
	@Operation(summary = "Enable or disable the login of an employee", description = "A disabled login cannot sign in "
			+ "again; tokens that were already issued stay valid until they expire.")
	@ApiResponse(responseCode = "200", description = "Login updated")
	@ApiResponse(responseCode = "400", description = "Invalid fields", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown employee or employee without a login",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "Employee is inactive or this is the last enabled administrator",
			content = @Content(mediaType = PROBLEM_JSON))
	public EmployeeAccountResponse setAccountEnabled(@PathVariable Long id,
			@Valid @RequestBody EmployeeAccountStatusRequest request) {
		return employeeService.setAccountEnabled(id, request.enabled());
	}

}
