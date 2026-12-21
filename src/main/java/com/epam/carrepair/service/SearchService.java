package com.epam.carrepair.service;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.epam.carrepair.domain.Normalisers;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.SearchCustomerResult;
import com.epam.carrepair.service.dto.SearchResponse;
import com.epam.carrepair.service.dto.SearchVehicleResult;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Global search over live customers and vehicles (Assumption 18). Rules:
 * <ul>
 * <li>The query is trimmed and must then have {@value #MIN_QUERY_LENGTH} to {@value #MAX_QUERY_LENGTH} characters
 * (400 otherwise).</li>
 * <li>Vehicles: VIN prefix or license-plate prefix, both compared in their stored (upper-case) form.</li>
 * <li>Customers: when the query contains a digit, a prefix of the normalised phone (spaces, dashes and parentheses
 * removed); a query without a leading {@code +} is also tried against the {@code +}-prefixed stored form. Otherwise a
 * case-insensitive "contains" on the full name.</li>
 * <li>{@code %}, {@code _} and the escape character {@code !} in the query are matched literally.</li>
 * <li>Soft-deleted customers and vehicles never appear. Access (ADMIN only, Assumption 19) is enforced by the
 * controller.</li>
 * </ul>
 * Both result pages use the same page number and size and a fixed order (customers by name, vehicles by VIN).
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class SearchService {

	public static final int MIN_QUERY_LENGTH = 2;
	public static final int MAX_QUERY_LENGTH = 100;

	static final char ESCAPE = '!';

	private final CustomerRepository customers;
	private final VehicleRepository vehicles;

	public SearchResponse search(String query, Pageable pageable) {
		String term = validTerm(query);
		Pageable unsorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
		return new SearchResponse(searchCustomers(term, unsorted), searchVehicles(term, unsorted));
	}

	private static String validTerm(String query) {
		String term = query == null ? "" : query.strip();
		if (term.length() < MIN_QUERY_LENGTH) {
			throw new InvalidRequestException("q",
					"The search text must have at least " + MIN_QUERY_LENGTH + " characters (spaces at the ends do not count).");
		}
		if (term.length() > MAX_QUERY_LENGTH) {
			throw new InvalidRequestException("q",
					"The search text must have at most " + MAX_QUERY_LENGTH + " characters.");
		}
		return term;
	}

	private PageResponse<SearchCustomerResult> searchCustomers(String term, Pageable pageable) {
		Page<Customer> page;
		if (containsDigit(term)) {
			String phone = Normalisers.phone(term);
			String plusForm = phone.startsWith("+") ? phone : "+" + phone;
			page = customers.searchLiveByPhone(prefix(phone), prefix(plusForm), pageable);
		}
		else {
			page = customers.searchLiveByName("%" + escape(term.toLowerCase(Locale.ROOT)) + "%", pageable);
		}
		return PageResponse.from(page, customer -> new SearchCustomerResult(customer.getId(), customer.getFullName(),
				customer.getPhone(), customer.getEmail()));
	}

	private PageResponse<SearchVehicleResult> searchVehicles(String term, Pageable pageable) {
		Page<Vehicle> page = vehicles.searchLive(prefix(Normalisers.vin(term)), prefix(Normalisers.licensePlate(term)),
				pageable);
		Map<Long, String> ownerNames = ownerNamesOf(page);
		return PageResponse.from(page, vehicle -> {
			Long ownerId = vehicle.getCustomer().getId();
			return new SearchVehicleResult(vehicle.getId(), ownerId, ownerNames.get(ownerId), vehicle.getMake(),
					vehicle.getModel(), vehicle.getModelYear(), vehicle.getVin(), vehicle.getLicensePlate());
		});
	}

	/** One query for the owners of the whole page instead of one per vehicle (the owner association is lazy). */
	private Map<Long, String> ownerNamesOf(Page<Vehicle> page) {
		if (page.isEmpty()) {
			return Map.of();
		}
		Set<Long> ownerIds = page.getContent().stream().map(vehicle -> vehicle.getCustomer().getId())
				.collect(Collectors.toSet());
		return customers.findAllById(ownerIds).stream()
				.collect(Collectors.toMap(Customer::getId, Customer::getFullName, (first, second) -> first));
	}

	private static boolean containsDigit(String term) {
		return term.chars().anyMatch(Character::isDigit);
	}

	private static String prefix(String value) {
		return escape(value) + "%";
	}

	/** Makes LIKE wildcards and the escape character itself match literally. */
	static String escape(String value) {
		StringBuilder escaped = new StringBuilder(value.length() + 4);
		for (int index = 0; index < value.length(); index++) {
			char character = value.charAt(index);
			if (character == ESCAPE || character == '%' || character == '_') {
				escaped.append(ESCAPE);
			}
			escaped.append(character);
		}
		return escaped.toString();
	}

}
