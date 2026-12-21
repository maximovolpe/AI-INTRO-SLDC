package com.epam.carrepair.web;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/search} through the real filter chain and method security. Tokens come from {@link JwtService} for
 * accounts that exist only as claims, and every row is created inside the rolled-back test transaction, so nothing is
 * left behind (in particular no login, which {@code AdminBootstrapRunnerIT} would notice). Fixture values use the
 * prefixes {@code Vexmoor}, {@code +44770099}, {@code SCTL} that no other test uses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SearchControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String PATH = "/api/search";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository orders;

	private Customer ann;
	private Customer ben;
	private Customer cat;
	private Vehicle annsCar;
	private Vehicle bensCar;

	private String adminAuth;
	private String mechanicAuth;
	private String customerAuth;

	@BeforeEach
	void seedAndIssueTokens() {
		Employee admin = employees.save(TestData.employee().fullName("Sid Searchadmin").role(Role.ADMIN).build());
		Employee mechanic = employees.save(TestData.employee().fullName("Sam Searchmech").build());
		ann = customers.save(TestData.customer().fullName("Ann Vexmoor").phone("+44 7700 990001").build());
		ben = customers.save(TestData.customer().fullName("Ben Vexmoor").phone("+44 7700 990002").build());
		cat = customers.save(TestData.customer().fullName("Cat Vexmoor").phone("+44 7700 990003").build());
		annsCar = vehicles.save(TestData.vehicle(ann).vin("SCTL0000000000001").licensePlate("VX 01 AAA").build());
		bensCar = vehicles.save(TestData.vehicle(ben).vin("SCTL0000000000002").licensePlate("VX 02 BBB").build());
		vehicles.saveAndFlush(TestData.vehicle(cat).vin("SCTL0000000000003").licensePlate("VX 03 CCC").build());

		adminAuth = token("sid", Role.ADMIN, admin.getId(), null);
		mechanicAuth = token("sam", Role.MECHANIC, mechanic.getId(), null);
		customerAuth = token("ann", Role.CUSTOMER, null, ann.getId());
	}

	@Test
	void returnsMatchingCustomersAndVehiclesWithEveryField() throws Exception {
		mockMvc.perform(get(PATH).param("q", "  sctl0000000000002 ").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.customers.content", hasSize(0)))
				.andExpect(jsonPath("$.customers.totalElements").value(0))
				.andExpect(jsonPath("$.vehicles.totalElements").value(1))
				.andExpect(jsonPath("$.vehicles.content[0].id").value(bensCar.getId()))
				.andExpect(jsonPath("$.vehicles.content[0].customerId").value(ben.getId()))
				.andExpect(jsonPath("$.vehicles.content[0].ownerName").value("Ben Vexmoor"))
				.andExpect(jsonPath("$.vehicles.content[0].make").value("Toyota"))
				.andExpect(jsonPath("$.vehicles.content[0].model").value("Corolla"))
				.andExpect(jsonPath("$.vehicles.content[0].modelYear").value(2018))
				.andExpect(jsonPath("$.vehicles.content[0].vin").value("SCTL0000000000002"))
				.andExpect(jsonPath("$.vehicles.content[0].licensePlate").value("VX 02 BBB"));

		mockMvc.perform(get(PATH).param("q", "vexMOOR").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customers.totalElements").value(3))
				.andExpect(jsonPath("$.customers.content[0].id").value(ann.getId()))
				.andExpect(jsonPath("$.customers.content[0].fullName").value("Ann Vexmoor"))
				.andExpect(jsonPath("$.customers.content[0].phone").value("+447700990001"))
				.andExpect(jsonPath("$.customers.content[0].email").value("alice@example.com"))
				.andExpect(jsonPath("$.vehicles.totalElements").value(0));
	}

	@Test
	void findsAPhoneTypedWithoutPlusAndWithFormatting() throws Exception {
		mockMvc.perform(get(PATH).param("q", "44 (7700) 99-0002").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customers.totalElements").value(1))
				.andExpect(jsonPath("$.customers.content[0].id").value(ben.getId()));
	}

	@Test
	void reportsPaginationMetadataForBothLists() throws Exception {
		mockMvc.perform(get(PATH).param("q", "SCTL").param("page", "1").param("size", "2")
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.page").value(1))
				.andExpect(jsonPath("$.vehicles.size").value(2))
				.andExpect(jsonPath("$.vehicles.totalElements").value(3))
				.andExpect(jsonPath("$.vehicles.totalPages").value(2))
				.andExpect(jsonPath("$.vehicles.content", hasSize(1)))
				.andExpect(jsonPath("$.vehicles.content[0].vin").value("SCTL0000000000003"))
				.andExpect(jsonPath("$.customers.page").value(1))
				.andExpect(jsonPath("$.customers.size").value(2))
				.andExpect(jsonPath("$.customers.totalElements").value(0))
				.andExpect(jsonPath("$.customers.totalPages").value(0));

		mockMvc.perform(get(PATH).param("q", "Vexmoor").param("page", "0").param("size", "2")
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customers.page").value(0))
				.andExpect(jsonPath("$.customers.size").value(2))
				.andExpect(jsonPath("$.customers.totalElements").value(3))
				.andExpect(jsonPath("$.customers.totalPages").value(2))
				.andExpect(jsonPath("$.customers.content[0].fullName").value("Ann Vexmoor"))
				.andExpect(jsonPath("$.customers.content[1].fullName").value("Ben Vexmoor"));
	}

	@Test
	void usesTheDefaultPageSizeAndCapsAnOversizedOne() throws Exception {
		mockMvc.perform(get(PATH).param("q", "SCTL").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.page").value(0))
				.andExpect(jsonPath("$.vehicles.size").value(PageRequests.DEFAULT_SIZE));
		mockMvc.perform(get(PATH).param("q", "SCTL").param("size", "1000").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.size").value(PageRequests.MAX_SIZE))
				.andExpect(jsonPath("$.customers.size").value(PageRequests.MAX_SIZE));
	}

	@Test
	void rejectsInvalidPaging() throws Exception {
		mockMvc.perform(get(PATH).param("q", "SCTL").param("page", "-1").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("page"));
		mockMvc.perform(get(PATH).param("q", "SCTL").param("size", "0").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("size"));
	}

	@Test
	void neverReturnsASoftDeletedCustomerOrVehicleButKeepsTheirOrdersReadableById() throws Exception {
		Employee advisor = employees.findAll().stream().filter(e -> "Sid Searchadmin".equals(e.getFullName()))
				.findFirst().orElseThrow();
		WorkOrder order = orders.saveAndFlush(TestData.workOrder(ann, annsCar, advisor));

		mockMvc.perform(delete("/api/customers/{id}", ann.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(get(PATH).param("q", "Ann Vexmoor").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customers.totalElements").value(0));
		mockMvc.perform(get(PATH).param("q", "+447700990001").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customers.totalElements").value(0));
		mockMvc.perform(get(PATH).param("q", "SCTL0000000000001").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.totalElements").value(0));
		mockMvc.perform(get(PATH).param("q", "vx 01").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.totalElements").value(0));
		mockMvc.perform(get(PATH).param("q", "Vexmoor").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.customers.totalElements").value(2))
				.andExpect(jsonPath("$.customers.content[0].fullName").value("Ben Vexmoor"));

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(order.getId()))
				.andExpect(jsonPath("$.customer.id").value(ann.getId()))
				.andExpect(jsonPath("$.customer.deleted").value(true));
	}

	@Test
	void neverReturnsAVehicleDeletedOnItsOwn() throws Exception {
		mockMvc.perform(delete("/api/vehicles/{id}", bensCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		mockMvc.perform(get(PATH).param("q", "SCTL").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.vehicles.totalElements").value(2))
				.andExpect(jsonPath("$.vehicles.content[0].vin").value("SCTL0000000000001"))
				.andExpect(jsonPath("$.vehicles.content[1].vin").value("SCTL0000000000003"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "a", "  a  " })
	void rejectsATextShorterThanTwoCharactersAfterTrimming(String query) throws Exception {
		mockMvc.perform(get(PATH).param("q", query).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("q"));
	}

	@Test
	void rejectsAMissingText() throws Exception {
		mockMvc.perform(get(PATH).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("q"));
	}

	@Test
	void rejectsATextLongerThanOneHundredCharacters() throws Exception {
		mockMvc.perform(get(PATH).param("q", "x".repeat(101)).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("q"));
	}

	@Test
	void answers401WithoutAToken() throws Exception {
		mockMvc.perform(get(PATH).param("q", "Vexmoor"))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
	}

	@Test
	void answers403ForAMechanic() throws Exception {
		mockMvc.perform(get(PATH).param("q", "Vexmoor").header("Authorization", mechanicAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@Test
	void answers403ForACustomer() throws Exception {
		mockMvc.perform(get(PATH).param("q", "Vexmoor").header("Authorization", customerAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@Test
	void answers403ForANonAdminEvenWithAnInvalidText() throws Exception {
		mockMvc.perform(get(PATH).param("q", "a").header("Authorization", mechanicAuth))
				.andExpect(status().isForbidden());
	}

	private String token(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", 9000L + username.length(), role,
				employeeId, customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

}
