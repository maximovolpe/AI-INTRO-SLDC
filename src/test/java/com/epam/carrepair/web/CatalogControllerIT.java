package com.epam.carrepair.web;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.TestData;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The service and part price lists through the real filter chain and method security. Tokens come from
 * {@link JwtService} for accounts that exist only as claims, and every row is created inside the test transaction and
 * rolled back, so no login is left behind for {@code AdminBootstrapRunnerIT}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CatalogControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private RepairServiceRepository services;
	@Autowired
	private PartRepository parts;
	@Autowired
	private LineItemRepository lines;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;

	private String adminAuth;
	private String mechanicAuth;
	private String customerAuth;

	@BeforeEach
	void issueTokens() {
		adminAuth = token("ada", Role.ADMIN, 1L, null);
		mechanicAuth = token("mario", Role.MECHANIC, 2L, null);
		customerAuth = token("alice", Role.CUSTOMER, null, 3L);
	}

	// services: ADMIN CRUD

	@Test
	void createsReadsUpdatesAndDeletesAServiceAsAdmin() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"code\":\"oil-change\",\"name\":\"  Oil change \",\"standardHours\":0.5,\"price\":49.9}"))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.code").value("OIL-CHANGE"))
				.andExpect(jsonPath("$.name").value("Oil change"))
				.andExpect(jsonPath("$.standardHours").value(0.5))
				.andExpect(jsonPath("$.price").value(49.9))
				.andExpect(jsonPath("$.active").value(true))
				.andReturn();
		int id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		assertThat(services.findById((long) id).orElseThrow().getPrice().scale()).isEqualTo(2);

		mockMvc.perform(get("/api/services/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id))
				.andExpect(jsonPath("$.code").value("OIL-CHANGE"));

		mockMvc.perform(put("/api/services/{id}", id).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(serviceFields("brake-pads", "Brake pads", "2", "120", false))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value("BRAKE-PADS"))
				.andExpect(jsonPath("$.standardHours").value(2))
				.andExpect(jsonPath("$.price").value(120))
				.andExpect(jsonPath("$.active").value(false));
		assertThat(services.findById((long) id).orElseThrow().getPrice()).isEqualTo(new BigDecimal("120.00"));

		mockMvc.perform(delete("/api/services/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/services/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
	}

	@Test
	void reportsAnUnknownServiceAsNotFoundOnEveryEndpointThatTakesAnId() throws Exception {
		mockMvc.perform(get("/api/services/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
		mockMvc.perform(put("/api/services/{id}", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(serviceFields("A", "Job", "1", "10", true))))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/services/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
	}

	@Test
	void listsEachInvalidServiceFieldOnceAsAProblem() throws Exception {
		Map<String, Object> invalid = new LinkedHashMap<>();
		invalid.put("code", "has space");
		invalid.put("name", "   ");
		invalid.put("standardHours", 0);
		invalid.put("price", -1);

		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(4))
				.andExpect(jsonPath("$.errors[0].field").value("code"))
				.andExpect(jsonPath("$.errors[1].field").value("name"))
				.andExpect(jsonPath("$.errors[2].field").value("price"))
				.andExpect(jsonPath("$.errors[3].field").value("standardHours"));
		assertThat(services.count()).isZero();
	}

	@Test
	void reportsEveryMissingServiceFieldOnCreateAndTheMissingActiveFlagOnUpdate() throws Exception {
		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(4));

		RepairService existing = services.save(TestData.repairService().build());
		Map<String, Object> withoutActive = serviceFields("A", "Job", "1", "10", true);
		withoutActive.remove("active");
		mockMvc.perform(put("/api/services/{id}", existing.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(withoutActive)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(1))
				.andExpect(jsonPath("$.errors[0].field").value("active"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"0.00", "-0.01", "0.001", "10000.00", "1e999999999", "-1e999999999", "1E+5"})
	void rejectsStandardHoursThatAreNotPositiveOrDoNotFitFourIntegerAndTwoFractionDigits(String hours) throws Exception {
		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"code\":\"A\",\"name\":\"Job\",\"standardHours\":" + hours + ",\"price\":10}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("standardHours"));
		assertThat(services.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"-0.01", "-1", "10.001", "10.005", "10000000000.00", "99999999999999999999",
			"1e999999999", "-1e999999999", "1E+30"})
	void rejectsPricesThatAreNegativeHaveMoreThanTwoDecimalsOrDoNotFitTwelveDigits(String price) throws Exception {
		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"code\":\"A\",\"name\":\"Job\",\"standardHours\":1,\"price\":" + price + "}"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.errors[0].field").value("price"));
		assertThat(services.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "0.00", "10", "10.5", "9999999999.99"})
	void acceptsPricesUpToTenIntegerDigitsAndNormalisesThemToTwoDecimals(String price) throws Exception {
		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"code\":\"A\",\"name\":\"Job\",\"standardHours\":1,\"price\":" + price + "}"))
				.andExpect(status().isCreated());

		BigDecimal stored = services.findByCode("A").orElseThrow().getPrice();
		assertThat(stored).isEqualByComparingTo(price);
		assertThat(stored.scale()).isEqualTo(2);
	}

	@Test
	void rejectsAPriceThatIsNotANumberAsAMalformedRequest() throws Exception {
		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"code\":\"A\",\"name\":\"Job\",\"standardHours\":1,\"price\":\"cheap\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "malformed-request"));
		assertThat(services.count()).isZero();
	}

	@Test
	void refusesADuplicateServiceCodeEvenInAnotherCaseAndOnUpdate() throws Exception {
		services.save(TestData.repairService().code("OIL-CHANGE").build());
		RepairService other = services.save(TestData.repairService().code("TYRES").name("Tyres").build());

		mockMvc.perform(post("/api/services").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(serviceFields("oil-change", "Again", "1", "10", null))))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));

		mockMvc.perform(put("/api/services/{id}", other.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(serviceFields("Oil-Change", "Tyres", "1", "10", true))))
				.andExpect(status().isConflict());

		mockMvc.perform(put("/api/services/{id}", other.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(serviceFields("tyres", "Tyres new", "1", "10", true))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Tyres new"));
	}

	// services: list, filter, paging

	@Test
	void pagesTheServiceList() throws Exception {
		services.save(TestData.repairService().code("C").name("Third").build());
		services.save(TestData.repairService().code("A").name("First").build());
		services.save(TestData.repairService().code("B").name("Second").build());

		mockMvc.perform(get("/api/services").param("page", "0").param("size", "2").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].code").value("A"))
				.andExpect(jsonPath("$.content[1].code").value("B"));
		mockMvc.perform(get("/api/services").param("page", "1").param("size", "2").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].code").value("C"));
		mockMvc.perform(get("/api/services").param("sort", "price,desc").header("Authorization", adminAuth))
				.andExpect(status().isOk());
	}

	@Test
	void usesTheDefaultServicePageSizeAndCapsAnOversizedOne() throws Exception {
		mockMvc.perform(get("/api/services").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(20));
		mockMvc.perform(get("/api/services").param("size", "1000").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100));
	}

	@Test
	void rejectsInvalidServicePagingSortAndFilterParameters() throws Exception {
		mockMvc.perform(get("/api/services").param("page", "-1").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("page"));
		mockMvc.perform(get("/api/services").param("size", "0").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("size"));
		mockMvc.perform(get("/api/services").param("sort", "nonsense").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("sort"));
		mockMvc.perform(get("/api/services").param("active", "maybe").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@Test
	void filtersTheServiceListByTheActiveFlagAndKeepsInactiveEntriesReadable() throws Exception {
		services.save(TestData.repairService().code("LIVE").build());
		RepairService retired = services.save(TestData.repairService().code("OLD").active(false).build());

		mockMvc.perform(get("/api/services").header("Authorization", mechanicAuth))
				.andExpect(jsonPath("$.totalElements").value(2));
		mockMvc.perform(get("/api/services").param("active", "true").header("Authorization", mechanicAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].code").value("LIVE"));
		mockMvc.perform(get("/api/services").param("active", "false").header("Authorization", mechanicAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].code").value("OLD"))
				.andExpect(jsonPath("$.content[0].active").value(false));
		mockMvc.perform(get("/api/services/{id}", retired.getId()).header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));
	}

	// services: referenced entries

	@Test
	void refusesToDeleteAServiceThatALineReferencesButLetsAnAdminRetireItWithoutChangingTheLine() throws Exception {
		RepairService used = services.save(TestData.repairService().price("49.90").build());
		WorkOrder order = orders.save(workOrder());
		lines.save(TestData.serviceLine(order, used, "2", "49.90"));

		mockMvc.perform(delete("/api/services/{id}", used.getId()).header("Authorization", adminAuth))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"))
				.andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("deactivate")));

		mockMvc.perform(put("/api/services/{id}", used.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(serviceFields("OIL-CHANGE", "Oil change", "0.5", "55", false))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.active").value(false));

		mockMvc.perform(get("/api/services/{id}", used.getId()).header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.price").value(55))
				.andExpect(jsonPath("$.active").value(false));
		assertThat(lines.findByWorkOrderIdOrderByIdAsc(order.getId())).singleElement()
				.satisfies(line -> assertThat(line.getUnitPrice()).isEqualByComparingTo("49.90"));
	}

	// services: roles

	@Test
	void letsAMechanicReadServicesButNotWriteThem() throws Exception {
		RepairService existing = services.save(TestData.repairService().build());

		mockMvc.perform(get("/api/services").header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].price").value(49.9));
		mockMvc.perform(get("/api/services/{id}", existing.getId()).header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value("OIL-CHANGE"));

		assertForbidden(mechanicAuth, HttpMethod.POST, "/api/services", body(serviceFields("NEW", "Job", "1", "1", null)));
		assertForbidden(mechanicAuth, HttpMethod.PUT, "/api/services/" + existing.getId(),
				body(serviceFields("NEW", "Job", "1", "1", true)));
		assertForbidden(mechanicAuth, HttpMethod.DELETE, "/api/services/" + existing.getId(), null);
		assertThat(services.count()).isEqualTo(1);
		assertThat(services.findById(existing.getId()).orElseThrow().getCode()).isEqualTo("OIL-CHANGE");
	}

	// parts: ADMIN CRUD

	@Test
	void createsReadsUpdatesAndDeletesAPartAsAdmin() throws Exception {
		MvcResult created = mockMvc.perform(post("/api/parts").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"sku\":\"flt-0001\",\"name\":\" Oil filter \",\"purchasePrice\":6.4,\"salePrice\":13}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.sku").value("FLT-0001"))
				.andExpect(jsonPath("$.name").value("Oil filter"))
				.andExpect(jsonPath("$.purchasePrice").value(6.4))
				.andExpect(jsonPath("$.salePrice").value(13))
				.andExpect(jsonPath("$.active").value(true))
				.andReturn();
		int id = JsonPath.read(created.getResponse().getContentAsString(), "$.id");
		Part stored = parts.findById((long) id).orElseThrow();
		assertThat(stored.getPurchasePrice().scale()).isEqualTo(2);
		assertThat(stored.getSalePrice().scale()).isEqualTo(2);

		mockMvc.perform(get("/api/parts/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.purchasePrice").value(6.4));

		mockMvc.perform(put("/api/parts/{id}", id).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(partFields("brk-0002", "Brake pad", "20", "39.99", false))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sku").value("BRK-0002"))
				.andExpect(jsonPath("$.purchasePrice").value(20))
				.andExpect(jsonPath("$.salePrice").value(39.99))
				.andExpect(jsonPath("$.active").value(false));

		mockMvc.perform(delete("/api/parts/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		mockMvc.perform(get("/api/parts/{id}", id).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
	}

	@Test
	void reportsAnUnknownPartAsNotFoundOnEveryEndpointThatTakesAnId() throws Exception {
		mockMvc.perform(get("/api/parts/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
		mockMvc.perform(put("/api/parts/{id}", 999999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(partFields("A", "Part", "1", "2", true))))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/parts/{id}", 999999).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
	}

	@Test
	void listsEachInvalidPartFieldOnceAsAProblem() throws Exception {
		Map<String, Object> invalid = new LinkedHashMap<>();
		invalid.put("sku", "");
		invalid.put("name", "x".repeat(201));
		invalid.put("purchasePrice", -5);
		invalid.put("salePrice", 1.234);

		mockMvc.perform(post("/api/parts").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body(invalid)))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors.length()").value(4))
				.andExpect(jsonPath("$.errors[0].field").value("name"))
				.andExpect(jsonPath("$.errors[1].field").value("purchasePrice"))
				.andExpect(jsonPath("$.errors[2].field").value("salePrice"))
				.andExpect(jsonPath("$.errors[3].field").value("sku"));
		assertThat(parts.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"-0.01", "10.001", "10000000000.00", "1e999999999", "-1e999999999", "1E+30"})
	void rejectsPartPricesThatAreNegativeHaveMoreThanTwoDecimalsOrDoNotFitTwelveDigits(String price) throws Exception {
		mockMvc.perform(post("/api/parts").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"sku\":\"A\",\"name\":\"Part\",\"purchasePrice\":" + price + ",\"salePrice\":1}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("purchasePrice"));
		mockMvc.perform(post("/api/parts").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"sku\":\"A\",\"name\":\"Part\",\"purchasePrice\":1,\"salePrice\":" + price + "}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("salePrice"));
		assertThat(parts.count()).isZero();
	}

	@Test
	void refusesADuplicateSkuEvenInAnotherCaseAndOnUpdate() throws Exception {
		parts.save(TestData.part().sku("FLT-0001").build());
		Part other = parts.save(TestData.part().sku("BRK-0002").build());

		mockMvc.perform(post("/api/parts").header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(partFields("flt-0001", "Again", "1", "2", null))))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		mockMvc.perform(put("/api/parts/{id}", other.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(partFields("Flt-0001", "Brake", "1", "2", true))))
				.andExpect(status().isConflict());
	}

	// parts: list, filter, paging

	@Test
	void pagesThePartListAndFiltersByTheActiveFlag() throws Exception {
		parts.save(TestData.part().sku("C").build());
		parts.save(TestData.part().sku("A").build());
		parts.save(TestData.part().sku("B").active(false).build());

		mockMvc.perform(get("/api/parts").param("size", "2").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(3))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andExpect(jsonPath("$.content[0].sku").value("A"))
				.andExpect(jsonPath("$.content[1].sku").value("B"));
		mockMvc.perform(get("/api/parts").param("page", "1").param("size", "2").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.content.length()").value(1))
				.andExpect(jsonPath("$.content[0].sku").value("C"));
		mockMvc.perform(get("/api/parts").param("active", "false").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].sku").value("B"));
		mockMvc.perform(get("/api/parts").param("active", "true").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.totalElements").value(2));
	}

	@Test
	void usesTheDefaultPartPageSizeCapsAnOversizedOneAndRejectsBadParameters() throws Exception {
		mockMvc.perform(get("/api/parts").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.size").value(20));
		mockMvc.perform(get("/api/parts").param("size", "1000").header("Authorization", adminAuth))
				.andExpect(jsonPath("$.size").value(100));
		mockMvc.perform(get("/api/parts").param("page", "-1").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get("/api/parts").param("sort", "nonsense").header("Authorization", adminAuth))
				.andExpect(status().isBadRequest());
	}

	@Test
	void doesNotAllowSortingByThePurchasePriceSoItsOrderCannotLeakToAMechanic() throws Exception {
		parts.save(TestData.part().sku("A").purchasePrice("9.00").build());
		parts.save(TestData.part().sku("B").purchasePrice("1.00").build());

		for (String auth : new String[] {adminAuth, mechanicAuth}) {
			mockMvc.perform(get("/api/parts").param("sort", "purchasePrice").header("Authorization", auth))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.errors[0].field").value("sort"));
		}
	}

	// parts: referenced entries

	@Test
	void refusesToDeleteAPartThatALineReferencesButLetsAnAdminRetireItWithoutChangingTheLine() throws Exception {
		Part used = parts.save(TestData.part().salePrice("12.99").build());
		WorkOrder order = orders.save(workOrder());
		lines.save(TestData.partLine(order, used, "1.5", "12.99"));

		mockMvc.perform(delete("/api/parts/{id}", used.getId()).header("Authorization", adminAuth))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));

		mockMvc.perform(put("/api/parts/{id}", used.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(partFields("FLT-0001", "Oil filter", "7", "15", false))))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/parts/{id}", used.getId()).header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.salePrice").value(15))
				.andExpect(jsonPath("$.active").value(false));
		assertThat(lines.findByWorkOrderIdOrderByIdAsc(order.getId())).singleElement()
				.satisfies(line -> assertThat(line.getUnitPrice()).isEqualByComparingTo("12.99"));
	}

	// parts: role-appropriate JSON

	@Test
	void keepsThePurchasePriceOutOfEveryMechanicResponseAndInEveryAdminResponse() throws Exception {
		Part part = parts.save(TestData.part().sku("FLT-0001").purchasePrice("6.40").salePrice("12.99").build());
		parts.save(TestData.part().sku("FLT-0002").purchasePrice("1.10").salePrice("2.20").active(false).build());

		String mechanicDetail = mockMvc.perform(get("/api/parts/{id}", part.getId()).header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.sku").value("FLT-0001"))
				.andExpect(jsonPath("$.salePrice").value(12.99))
				.andReturn().getResponse().getContentAsString();
		String mechanicList = mockMvc.perform(get("/api/parts").header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content.length()").value(2))
				.andReturn().getResponse().getContentAsString();

		// The field must be absent, which a jsonPath(...).doesNotExist() check cannot tell from a null value.
		assertThat(json.readTree(mechanicDetail).has("purchasePrice")).isFalse();
		assertThat(mechanicDetail).doesNotContain("purchasePrice").doesNotContain("6.4");
		json.readTree(mechanicList).get("content").forEach(item -> assertThat(item.has("purchasePrice")).isFalse());
		assertThat(mechanicList).doesNotContain("purchasePrice").doesNotContain("6.4").doesNotContain("1.1");

		String adminDetail = mockMvc.perform(get("/api/parts/{id}", part.getId()).header("Authorization", adminAuth))
				.andReturn().getResponse().getContentAsString();
		String adminList = mockMvc.perform(get("/api/parts").header("Authorization", adminAuth))
				.andReturn().getResponse().getContentAsString();
		assertThat(json.readTree(adminDetail).get("purchasePrice").decimalValue()).isEqualByComparingTo("6.40");
		json.readTree(adminList).get("content").forEach(item -> assertThat(item.has("purchasePrice")).isTrue());
	}

	@Test
	void letsAMechanicReadPartsButNotWriteThem() throws Exception {
		Part existing = parts.save(TestData.part().build());

		assertForbidden(mechanicAuth, HttpMethod.POST, "/api/parts", body(partFields("NEW", "Part", "1", "2", null)));
		assertForbidden(mechanicAuth, HttpMethod.PUT, "/api/parts/" + existing.getId(),
				body(partFields("NEW", "Part", "1", "2", true)));
		assertForbidden(mechanicAuth, HttpMethod.DELETE, "/api/parts/" + existing.getId(), null);

		assertThat(parts.count()).isEqualTo(1);
		assertThat(parts.findById(existing.getId()).orElseThrow().getSku()).isEqualTo("FLT-0001");
	}

	// authentication and authorization matrix

	static Stream<Arguments> everyEndpoint() {
		String service = "{\"code\":\"A\",\"name\":\"Job\",\"standardHours\":1,\"price\":10}";
		String serviceUpdate = "{\"code\":\"A\",\"name\":\"Job\",\"standardHours\":1,\"price\":10,\"active\":true}";
		String part = "{\"sku\":\"A\",\"name\":\"Part\",\"purchasePrice\":1,\"salePrice\":2}";
		String partUpdate = "{\"sku\":\"A\",\"name\":\"Part\",\"purchasePrice\":1,\"salePrice\":2,\"active\":true}";
		return Stream.of(
				Arguments.of(HttpMethod.POST, "/api/services", service),
				Arguments.of(HttpMethod.GET, "/api/services", null),
				Arguments.of(HttpMethod.GET, "/api/services/1", null),
				Arguments.of(HttpMethod.PUT, "/api/services/1", serviceUpdate),
				Arguments.of(HttpMethod.DELETE, "/api/services/1", null),
				Arguments.of(HttpMethod.POST, "/api/parts", part),
				Arguments.of(HttpMethod.GET, "/api/parts", null),
				Arguments.of(HttpMethod.GET, "/api/parts/1", null),
				Arguments.of(HttpMethod.PUT, "/api/parts/1", partUpdate),
				Arguments.of(HttpMethod.DELETE, "/api/parts/1", null));
	}

	@ParameterizedTest
	@MethodSource("everyEndpoint")
	void answers401WithoutAToken(HttpMethod method, String path, String body) throws Exception {
		mockMvc.perform(request(method, path, body))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
	}

	@ParameterizedTest
	@MethodSource("everyEndpoint")
	void answers403ForACustomerOnEveryEndpoint(HttpMethod method, String path, String body) throws Exception {
		mockMvc.perform(request(method, path, body).header("Authorization", customerAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	// OpenAPI

	@Test
	void documentsTheFlatPricePerJobTheInformationalHoursAndBothPartVariants() throws Exception {
		String docs = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		tools.jackson.databind.JsonNode root = json.readTree(docs);

		assertThat(root.at("/paths/~1api~1services/post/description").asString())
				.contains("flat price per job").contains("informational");
		assertThat(root.at("/paths/~1api~1services/get/description").asString())
				.contains("flat price per job").contains("informational");
		assertThat(root.at("/paths/~1api~1services~1{id}/get/description").asString())
				.contains("flat price per job").contains("informational");
		assertThat(root.at("/paths/~1api~1parts/post/description").asString()).contains("purchase price");
		assertThat(root.at("/paths/~1api~1parts~1{id}/get/description").asString()).contains("MECHANIC");
		assertThat(root.at("/components/schemas/MechanicPartResponse/properties").has("purchasePrice")).isFalse();
		assertThat(root.at("/components/schemas/AdminPartResponse/properties").has("purchasePrice")).isTrue();
		for (String path : new String[] {"/api/services", "/api/services/{id}", "/api/parts", "/api/parts/{id}"}) {
			assertThat(root.at("/paths").has(path)).as(path).isTrue();
		}
	}

	// helpers

	private void assertForbidden(String auth, HttpMethod method, String path, String body) throws Exception {
		ResultActions result = mockMvc.perform(request(method, path, body).header("Authorization", auth));
		result.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	private String token(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", 9000L + username.length(), role,
				employeeId, customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

	private WorkOrder workOrder() {
		Customer customer = customers.save(TestData.customer().build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).build());
		Employee advisor = employees.save(TestData.employee().role(Role.ADMIN).build());
		return TestData.workOrder(customer, vehicle, advisor);
	}

	private static MockHttpServletRequestBuilder request(HttpMethod method, String path, String body) {
		MockHttpServletRequestBuilder builder = switch (method.name()) {
			case "POST" -> post(path);
			case "PUT" -> put(path);
			case "DELETE" -> delete(path);
			default -> get(path);
		};
		return body == null ? builder : builder.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private static Map<String, Object> serviceFields(String code, String name, String hours, String price, Boolean active) {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("code", code);
		fields.put("name", name);
		fields.put("standardHours", new BigDecimal(hours));
		fields.put("price", new BigDecimal(price));
		if (active != null) {
			fields.put("active", active);
		}
		return fields;
	}

	private static Map<String, Object> partFields(String sku, String name, String purchasePrice, String salePrice,
			Boolean active) {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put("sku", sku);
		fields.put("name", name);
		fields.put("purchasePrice", new BigDecimal(purchasePrice));
		fields.put("salePrice", new BigDecimal(salePrice));
		if (active != null) {
			fields.put("active", active);
		}
		return fields;
	}

	private String body(Map<String, Object> fields) {
		return json.writeValueAsString(fields);
	}

}
