package com.epam.carrepair.service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PaymentRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.WorkOrderPhotoRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.dto.EmployeeAccountRequest;
import com.epam.carrepair.service.dto.EmployeeAccountResponse;
import com.epam.carrepair.service.dto.EmployeeCreateRequest;
import com.epam.carrepair.service.dto.EmployeeResponse;
import com.epam.carrepair.service.dto.EmployeeUpdateRequest;
import com.epam.carrepair.service.dto.PageResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Employees and their logins. Rules kept here:
 * <ul>
 * <li>A login exists at most once per employee, its username is unique, and its password is stored as a hash only.</li>
 * <li>Invariant: an enabled login always belongs to an active employee. Deactivating an employee disables the login,
 * and a login of an inactive employee cannot be enabled.</li>
 * <li>The last enabled administrator login can never be disabled, demoted, deactivated or deleted. The operations
 * that could break this lock all enabled administrator logins first, so two of them cannot race past the check.</li>
 * <li>An employee that orders, lines, payments or photos refer to is never deleted (deactivate instead).</li>
 * </ul>
 * Disabling or changing the role of a login does not affect tokens that were already issued: they expire by their
 * lifetime.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class EmployeeService {

	private static final Logger LOG = LoggerFactory.getLogger(EmployeeService.class);

	private static final String LAST_ADMIN_MESSAGE = "The last enabled administrator login cannot be disabled, "
			+ "demoted, deactivated or deleted.";

	private final EmployeeRepository employees;
	private final UserAccountRepository accounts;
	private final WorkOrderRepository workOrders;
	private final LineItemRepository lineItems;
	private final PaymentRepository payments;
	private final WorkOrderPhotoRepository photos;
	private final PasswordEncoder passwordEncoder;

	public EmployeeResponse create(EmployeeCreateRequest request) {
		if (request.account() != null) {
			ensureUsernameFree(request.account().username());
		}
		Employee employee = new Employee(request.fullName().strip(), request.role(), request.hourlyRate());
		employee.setSpecialization(cleanOptional(request.specialization()));
		employees.save(employee);
		UserAccount account = request.account() == null ? null : saveAccount(employee, request.account());
		LOG.info("Employee {} created with role {}{}", employee.getId(), employee.getRole(),
				account == null ? "" : " and a login");
		return toResponse(employee, account);
	}

	@Transactional(readOnly = true)
	public PageResponse<EmployeeResponse> list(Role role, Boolean active, Pageable pageable) {
		Specification<Employee> filter = Specification.unrestricted();
		if (role != null) {
			filter = filter.and((root, query, builder) -> builder.equal(root.get("role"), role));
		}
		if (active != null) {
			filter = filter.and((root, query, builder) -> builder.equal(root.get("active"), active));
		}
		// The id breaks ties so that paging through equal sort values is stable.
		Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				pageable.getSort().and(Sort.by("id")));
		Page<Employee> page = employees.findAll(filter, stable);
		Map<Long, UserAccount> accountsByEmployee = accountsOf(page.getContent());
		return PageResponse.from(page, employee -> toResponse(employee, accountsByEmployee.get(employee.getId())));
	}

	@Transactional(readOnly = true)
	public EmployeeResponse get(Long id) {
		Employee employee = requireEmployee(id);
		return toResponse(employee, accounts.findByEmployeeId(id).orElse(null));
	}

	public EmployeeResponse update(Long id, EmployeeUpdateRequest request) {
		List<UserAccount> admins = lockEnabledAdmins();
		Employee employee = requireEmployee(id);
		UserAccount account = accounts.findByEmployeeId(id).orElse(null);
		boolean newActive = request.active();
		if (account != null && isEnabledAdmin(account) && (request.role() != Role.ADMIN || !newActive)) {
			ensureAnotherEnabledAdmin(admins);
		}
		employee.setFullName(request.fullName().strip());
		employee.setRole(request.role());
		employee.setHourlyRate(request.hourlyRate());
		employee.setSpecialization(cleanOptional(request.specialization()));
		employee.setActive(newActive);
		if (account != null) {
			account.setRole(employee.getRole());
			if (!newActive) {
				account.setEnabled(false);
			}
		}
		employees.flush();
		LOG.info("Employee {} updated (role {}, active {})", id, employee.getRole(), newActive);
		return toResponse(employee, account);
	}

	public void delete(Long id) {
		List<UserAccount> admins = lockEnabledAdmins();
		Employee employee = requireEmployee(id);
		if (workOrders.existsByAdvisorIdOrMechanicId(id, id) || lineItems.existsByPerformedById(id)) {
			throw new ConflictException("Employee " + id + " is referenced by work orders and cannot be deleted; "
					+ "deactivate the employee instead.");
		}
		UserAccount account = accounts.findByEmployeeId(id).orElse(null);
		if (account != null) {
			if (payments.existsByRecordedById(account.getId()) || photos.existsByUploadedById(account.getId())) {
				throw new ConflictException("The login of employee " + id + " recorded payments or uploaded photos "
						+ "and cannot be deleted; deactivate the employee instead.");
			}
			if (isEnabledAdmin(account)) {
				ensureAnotherEnabledAdmin(admins);
			}
			accounts.delete(account);
			accounts.flush();
		}
		employees.delete(employee);
		// Flushed here so a reference that appeared concurrently fails inside this method (409), not at commit.
		employees.flush();
		LOG.info("Employee {} deleted", id);
	}

	public EmployeeAccountResponse createAccount(Long employeeId, EmployeeAccountRequest request) {
		Employee employee = requireEmployee(employeeId);
		if (accounts.existsByEmployeeId(employeeId)) {
			throw new ConflictException("Employee " + employeeId + " already has a login.");
		}
		if (!employee.isActive()) {
			throw new ConflictException("Employee " + employeeId + " is inactive; reactivate the employee before "
					+ "creating a login.");
		}
		ensureUsernameFree(request.username());
		UserAccount account = saveAccount(employee, request);
		LOG.info("Login {} created for employee {}", account.getId(), employeeId);
		return toResponse(account);
	}

	public EmployeeAccountResponse setAccountEnabled(Long employeeId, boolean enabled) {
		List<UserAccount> admins = lockEnabledAdmins();
		Employee employee = requireEmployee(employeeId);
		UserAccount account = accounts.findByEmployeeId(employeeId)
				.orElseThrow(() -> new ResourceNotFoundException("Employee " + employeeId + " has no login"));
		if (enabled && !employee.isActive()) {
			throw new ConflictException("Employee " + employeeId + " is inactive; reactivate the employee before "
					+ "enabling the login.");
		}
		if (!enabled && isEnabledAdmin(account)) {
			ensureAnotherEnabledAdmin(admins);
		}
		account.setEnabled(enabled);
		accounts.flush();
		LOG.info("Login {} of employee {} {}", account.getId(), employeeId, enabled ? "enabled" : "disabled");
		return toResponse(account);
	}

	/**
	 * The entry point for assigning an employee to a work order or a line item: the employee must exist (404) and be
	 * an active mechanic (409).
	 */
	@Transactional(readOnly = true)
	public Employee requireActiveMechanic(Long id) {
		Employee employee = requireEmployee(id);
		if (employee.getRole() != Role.MECHANIC || !employee.isActive()) {
			throw new ConflictException("Employee " + id + " is not an active mechanic.");
		}
		return employee;
	}

	private Employee requireEmployee(Long id) {
		return employees.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Employee", id));
	}

	private List<UserAccount> lockEnabledAdmins() {
		return accounts.findEnabledByRoleForUpdate(Role.ADMIN);
	}

	private static boolean isEnabledAdmin(UserAccount account) {
		return account.isEnabled() && account.getRole() == Role.ADMIN;
	}

	/** The caller has established that {@code admins} contains the account that is about to stop being one. */
	private static void ensureAnotherEnabledAdmin(List<UserAccount> admins) {
		if (admins.size() <= 1) {
			throw new ConflictException(LAST_ADMIN_MESSAGE);
		}
	}

	private void ensureUsernameFree(String username) {
		if (accounts.existsByUsername(username)) {
			throw new ConflictException("The username is already taken.");
		}
	}

	private UserAccount saveAccount(Employee employee, EmployeeAccountRequest request) {
		// Flushed so a username that was taken concurrently fails here (409), not at commit.
		return accounts.saveAndFlush(
				UserAccount.forEmployee(request.username(), passwordEncoder.encode(request.password()), employee));
	}

	private Map<Long, UserAccount> accountsOf(List<Employee> page) {
		if (page.isEmpty()) {
			return Map.of();
		}
		List<Long> ids = page.stream().map(Employee::getId).toList();
		return accounts.findByEmployeeIdIn(ids).stream()
				.collect(Collectors.toMap(account -> account.getEmployee().getId(), Function.identity()));
	}

	private static String cleanOptional(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static EmployeeResponse toResponse(Employee employee, UserAccount account) {
		return new EmployeeResponse(employee.getId(), employee.getFullName(), employee.getRole(),
				employee.getHourlyRate(), employee.getSpecialization(), employee.isActive(),
				account == null ? null : toResponse(account));
	}

	private static EmployeeAccountResponse toResponse(UserAccount account) {
		return new EmployeeAccountResponse(account.getId(), account.getUsername(), account.getRole(),
				account.isEnabled());
	}

}
