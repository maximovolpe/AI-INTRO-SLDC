package com.epam.carrepair.service;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.dto.CustomerAccountRequest;
import com.epam.carrepair.service.dto.CustomerAccountResponse;
import com.epam.carrepair.service.dto.CustomerRequest;
import com.epam.carrepair.service.dto.CustomerResponse;
import com.epam.carrepair.service.dto.PageResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customers and their logins. Rules kept here:
 * <ul>
 * <li>Customers are never removed. Deleting marks the customer (soft-delete), soft-deletes its vehicles and disables
 * its login in one transaction. Work orders keep pointing at the customer, so history stays readable through
 * {@code get}; only {@code list} hides deleted customers.</li>
 * <li>Deleting is idempotent: deleting a customer that is already deleted succeeds and changes nothing.</li>
 * <li>A deleted customer cannot be changed and cannot be given a login: {@link #requireActive(Long)} answers 409.</li>
 * <li>Phone and email are not unique, so re-creating a deleted customer, or two family members sharing a phone,
 * is allowed. Login usernames are unique across all logins, including those of deleted customers (the login stays,
 * disabled, as history), so a username is not freed by deleting its customer.</li>
 * <li>Invariant: an enabled login never belongs to a deleted customer. A customer has at most one login.</li>
 * </ul>
 * Disabling a login or deleting a customer does not affect tokens that were already issued: they expire by their
 * lifetime.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class CustomerService {

	private static final Logger LOG = LoggerFactory.getLogger(CustomerService.class);

	private final CustomerRepository customers;
	private final VehicleRepository vehicles;
	private final UserAccountRepository accounts;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;

	public CustomerResponse create(CustomerRequest request) {
		Customer customer = customers.save(new Customer(request.fullName().strip(), request.phone(),
				cleanEmail(request.email()), clock.instant()));
		LOG.info("Customer {} created", customer.getId());
		return toResponse(customer, null);
	}

	/** Live customers only; deleted ones stay reachable by id. */
	@Transactional(readOnly = true)
	public PageResponse<CustomerResponse> list(Pageable pageable) {
		// The id breaks ties so that paging through equal sort values is stable.
		Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				pageable.getSort().and(Sort.by("id")));
		Page<Customer> page = customers.findAllByDeletedFalse(stable);
		Map<Long, UserAccount> accountsByCustomer = accountsOf(page.getContent());
		return PageResponse.from(page, customer -> toResponse(customer, accountsByCustomer.get(customer.getId())));
	}

	/** Returns the customer even when it is deleted (the response says so). */
	@Transactional(readOnly = true)
	public CustomerResponse get(Long id) {
		Customer customer = requireCustomer(id);
		return toResponse(customer, accounts.findByCustomerId(id).orElse(null));
	}

	public CustomerResponse update(Long id, CustomerRequest request) {
		Customer customer = requireActiveCustomer(id);
		customer.setFullName(request.fullName().strip());
		customer.setPhone(request.phone());
		customer.setEmail(cleanEmail(request.email()));
		customers.flush();
		LOG.info("Customer {} updated", id);
		return toResponse(customer, accounts.findByCustomerId(id).orElse(null));
	}

	/**
	 * Soft-deletes the customer, its vehicles and disables its login. Idempotent: an already deleted customer is left
	 * as it is (its vehicles and login were handled when it was deleted, and neither can be added to a deleted
	 * customer).
	 */
	public void delete(Long id) {
		Customer customer = requireCustomer(id);
		if (customer.isDeleted()) {
			LOG.debug("Customer {} was already deleted", id);
			return;
		}
		customer.markDeleted(clock.instant());
		// The bulk update flushes the customer first and then clears the persistence context, so the login is loaded
		// afterwards.
		int vehicleCount = vehicles.softDeleteByCustomerId(id, customer.getDeletedAt());
		accounts.findByCustomerId(id).ifPresent(account -> account.setEnabled(false));
		LOG.info("Customer {} deleted together with {} vehicle(s)", id, vehicleCount);
	}

	public CustomerAccountResponse createAccount(Long customerId, CustomerAccountRequest request) {
		requireActiveCustomer(customerId);
		if (accounts.existsByCustomerId(customerId)) {
			throw new ConflictException("Customer " + customerId + " already has a login.");
		}
		if (accounts.existsByUsername(request.username())) {
			throw new ConflictException("The username is already taken.");
		}
		// Flushed so a username that was taken concurrently fails here (409), not at commit.
		UserAccount account = accounts.saveAndFlush(
				UserAccount.forCustomer(request.username(), passwordEncoder.encode(request.password()), customerId));
		LOG.info("Login {} created for customer {}", account.getId(), customerId);
		return toResponse(account);
	}

	public CustomerAccountResponse setAccountEnabled(Long customerId, boolean enabled) {
		Customer customer = requireCustomer(customerId);
		UserAccount account = accounts.findByCustomerId(customerId)
				.orElseThrow(() -> new ResourceNotFoundException("Customer " + customerId + " has no login"));
		if (enabled && customer.isDeleted()) {
			throw new ConflictException("Customer " + customerId + " is deleted; its login cannot be enabled.");
		}
		account.setEnabled(enabled);
		accounts.flush();
		LOG.info("Login {} of customer {} {}", account.getId(), customerId, enabled ? "enabled" : "disabled");
		return toResponse(account);
	}

	/**
	 * The entry point for creating a vehicle or a work order for a customer: the customer must exist (404) and not be
	 * deleted (409).
	 */
	@Transactional(readOnly = true)
	public Customer requireActive(Long id) {
		return requireActiveCustomer(id);
	}

	/**
	 * Like {@link #requireActive(Long)}, but also takes a row lock on the customer until the surrounding transaction
	 * ends. Use it when the caller is about to attach something to the customer (a vehicle, a transfer): the soft-delete
	 * cascade of {@link #delete(Long)} then waits for the new row, so nothing can survive the cascade, and a caller that
	 * arrives after the delete committed sees the customer as deleted (409). Needs a read-write transaction.
	 */
	public Customer requireActiveForUpdate(Long id) {
		Customer customer = customers.findByIdForUpdate(id).orElseThrow(() -> ResourceNotFoundException.of("Customer", id));
		if (customer.isDeleted()) {
			throw new ConflictException("Customer " + id + " is deleted.");
		}
		return customer;
	}

	private Customer requireCustomer(Long id) {
		return customers.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Customer", id));
	}

	private Customer requireActiveCustomer(Long id) {
		Customer customer = requireCustomer(id);
		if (customer.isDeleted()) {
			throw new ConflictException("Customer " + id + " is deleted.");
		}
		return customer;
	}

	private Map<Long, UserAccount> accountsOf(List<Customer> page) {
		if (page.isEmpty()) {
			return Map.of();
		}
		List<Long> ids = page.stream().map(Customer::getId).toList();
		return accounts.findByCustomerIdIn(ids).stream()
				.collect(Collectors.toMap(UserAccount::getCustomerId, Function.identity()));
	}

	private static String cleanEmail(String email) {
		return email == null || email.isBlank() ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	private static CustomerResponse toResponse(Customer customer, UserAccount account) {
		return new CustomerResponse(customer.getId(), customer.getFullName(), customer.getPhone(), customer.getEmail(),
				customer.isDeleted(), customer.getDeletedAt(), customer.getCreatedAt(),
				account == null ? null : toResponse(account));
	}

	private static CustomerAccountResponse toResponse(UserAccount account) {
		return new CustomerAccountResponse(account.getId(), account.getUsername(), account.isEnabled());
	}

}
