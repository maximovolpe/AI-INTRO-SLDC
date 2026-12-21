package com.epam.carrepair.web;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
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
 * Line item endpoints through the real filter chain, method security, the access policy, the edit window, the database
 * and the audit log. Tokens come from {@link JwtService} (no login rows), and everything is created inside the test
 * transaction and rolled back, so {@code AdminBootstrapRunnerIT} is unaffected. The test and the requests share one
 * persistence context: state a test changes directly goes through the repositories.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LineItemControllerIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String PURCHASE_PRICE = "6.40";
	private static final Pattern MONEY_FIELD =
			Pattern.compile("\"(total|outstandingBalance|unitPrice|lineTotal|quantity)\":([^,}\\]]+)");

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JsonMapper json;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository orders;
	@Autowired
	private LineItemRepository lines;
	@Autowired
	private RepairServiceRepository services;
	@Autowired
	private PartRepository parts;

	private Employee adminEmployee;
	private Employee mario;
	private Employee olga;
	private Customer alice;
	private Customer bob;
	private Vehicle alicesCar;
	private RepairService oilChange;
	private Part filter;

	private String adminAuth;
	private String marioAuth;
	private String olgaAuth;
	private String aliceAuth;
	private String bobAuth;

	@BeforeEach
	void seedPeopleCatalogueAndTokens() {
		adminEmployee = employees.save(TestData.employee().fullName("Ada Admin").role(Role.ADMIN).build());
		mario = employees.save(TestData.employee().fullName("Mario Mechanic").build());
		olga = employees.save(TestData.employee().fullName("Olga Other").build());
		alice = customers.save(TestData.customer().fullName("Alice Example").phone("+34600111222").build());
		bob = customers.save(TestData.customer().fullName("Bob Example").phone("+34600333444").build());
		alicesCar = vehicles.save(TestData.vehicle(alice).vin("JTDKN3DU0A0000001").licensePlate("ABC-1234").build());
		oilChange = services.save(TestData.repairService().code("OIL").name("Oil change").price("49.90")
				.standardHours("1.50").build());
		filter = parts.save(TestData.part().sku("FLT-1").name("Oil filter").purchasePrice(PURCHASE_PRICE)
				.salePrice("12.99").build());

		adminAuth = token("ada", Role.ADMIN, adminEmployee.getId(), null);
		marioAuth = token("mario", Role.MECHANIC, mario.getId(), null);
		olgaAuth = token("olga", Role.MECHANIC, olga.getId(), null);
		aliceAuth = token("alice", Role.CUSTOMER, null, alice.getId());
		bobAuth = token("bob", Role.CUSTOMER, null, bob.getId());
	}

	// add, update, delete as ADMIN

	@Test
	void letsAnAdminAddServiceAndPartLinesAndReturnsTheServerComputedTotalWithTwoDecimals() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.APPOINTMENT);

		MvcResult first = addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 2))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.lineItems.length()").value(1))
				.andExpect(jsonPath("$.lineItems[0].kind").value("SERVICE"))
				.andExpect(jsonPath("$.lineItems[0].serviceId").value(oilChange.getId()))
				.andExpect(jsonPath("$.lineItems[0].code").value("OIL"))
				.andExpect(jsonPath("$.lineItems[0].name").value("Oil change"))
				.andExpect(jsonPath("$.lineItems[0].performer.id").value(adminEmployee.getId()))
				.andReturn();
		MvcResult second = addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 1.5))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.lineItems.length()").value(2))
				.andExpect(jsonPath("$.lineItems[1].kind").value("PART"))
				.andExpect(jsonPath("$.lineItems[1].partId").value(filter.getId()))
				.andExpect(jsonPath("$.lineItems[1].code").value("FLT-1"))
				.andReturn();

		// 2 x 49.90 = 99.80; 1.50 x 12.99 = 19.485 -> 19.49; total 119.29
		String raw = second.getResponse().getContentAsString();
		assertThat(raw).contains("\"total\":119.29").contains("\"outstandingBalance\":119.29")
				.contains("\"unitPrice\":49.90").contains("\"lineTotal\":99.80").contains("\"quantity\":2.00")
				.contains("\"quantity\":1.50").contains("\"unitPrice\":12.99").contains("\"lineTotal\":19.49");
		assertThat(first.getResponse().getContentAsString()).contains("\"total\":99.80");
		assertThat(storedTotal(order)).isEqualByComparingTo("119.29");
		assertThat(sumOfStoredLineTotals(order)).isEqualByComparingTo("119.29");

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lineItems.length()").value(2))
				.andExpect(jsonPath("$.total").value(119.29));
	}

	@Test
	void ignoresATotalAndALineTotalSentByTheClient() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.APPOINTMENT);
		Map<String, Object> fields = line("serviceId", oilChange.getId(), "quantity", 1);
		fields.put("total", 1.00);
		fields.put("lineTotal", 1.00);

		addLine(adminAuth, order, fields)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.total").value(49.90))
				.andExpect(jsonPath("$.lineItems[0].lineTotal").value(49.90));

		assertThat(storedTotal(order)).isEqualByComparingTo("49.90");
	}

	@Test
	void updatesTheQuantityDeletesALineAndRecomputesTheTotalEachTime() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 2)).andExpect(status().isCreated());
		JsonNode afterSecond = parse(addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 1.5))
				.andExpect(status().isCreated()).andReturn());
		long serviceLineId = afterSecond.get("lineItems").get(0).get("id").asLong();
		long partLineId = afterSecond.get("lineItems").get(1).get("id").asLong();

		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), partLineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 3))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(138.77))
				.andExpect(jsonPath("$.lineItems[1].quantity").value(3.00))
				.andExpect(jsonPath("$.lineItems[1].lineTotal").value(38.97));
		assertThat(storedTotal(order)).isEqualByComparingTo("138.77");

		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), serviceLineId)
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(38.97))
				.andExpect(jsonPath("$.lineItems.length()").value(1));
		assertThat(storedTotal(order)).isEqualByComparingTo("38.97");
		assertThat(sumOfStoredLineTotals(order)).isEqualByComparingTo("38.97");

		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), partLineId)
						.header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lineItems.length()").value(0));
		assertThat(storedTotal(order)).isEqualByComparingTo("0.00");
	}

	@Test
	void writesOneTotalChangeAuditEntryPerAmountChangeWithTheOldAndNewTotal() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		JsonNode added = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isCreated()).andReturn());
		long lineId = added.get("lineItems").get(0).get("id").asLong();
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 3))))
				.andExpect(status().isOk());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
				.header("Authorization", adminAuth)).andExpect(status().isOk());

		MvcResult audit = mockMvc.perform(get("/api/audit-log").header("Authorization", adminAuth)
						.param("entityType", "WORK_ORDER").param("entityId", String.valueOf(order.getId()))
						.param("sort", "id,asc"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(3))
				.andReturn();
		JsonNode entries = parse(audit).get("content");
		assertThat(entries.get(0).get("action").asString()).isEqualTo("TOTAL_CHANGE");
		assertThat(entries.get(0).get("oldValue").asString()).isEqualTo("0.00");
		assertThat(entries.get(0).get("newValue").asString()).isEqualTo("49.90");
		assertThat(entries.get(1).get("oldValue").asString()).isEqualTo("49.90");
		assertThat(entries.get(1).get("newValue").asString()).isEqualTo("149.70");
		assertThat(entries.get(2).get("oldValue").asString()).isEqualTo("149.70");
		assertThat(entries.get(2).get("newValue").asString()).isEqualTo("0.00");
		assertThat(entries.get(0).get("actorUsername").asString()).isEqualTo("ada");
		assertThat(audit.getResponse().getContentAsString()).doesNotContain(PURCHASE_PRICE);
	}

	@Test
	void writesNoAuditEntryForARepeatedUpdateThatChangesNothingButMovesTheVersionForARealChange() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		long v0 = storedVersion(order);
		JsonNode added = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 2))
				.andExpect(status().isCreated()).andReturn());
		long lineId = added.get("lineItems").get(0).get("id").asLong();
		long v1 = storedVersion(order);
		assertThat(v1).isEqualTo(v0 + 1);
		assertThat(auditCount(order)).isEqualTo(1);

		for (int i = 0; i < 2; i++) {
			mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
							.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
							.content(body(Map.of("quantity", 2))))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.total").value(99.80));
		}

		assertThat(auditCount(order)).isEqualTo(1);
		assertThat(storedVersion(order)).isEqualTo(v1);
	}

	@Test
	void movesTheOrderVersionByExactlyOneOnEveryChangeThatMovesTheTotal() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		long version = storedVersion(order);

		JsonNode added = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isCreated()).andReturn());
		assertThat(storedVersion(order)).as("add that changes the total").isEqualTo(version + 1);
		long lineId = added.get("lineItems").get(0).get("id").asLong();

		Map<String, Object> free = line("serviceId", oilChange.getId(), "quantity", 1);
		free.put("unitPrice", 0);
		addLine(adminAuth, order, free).andExpect(status().isCreated()).andExpect(jsonPath("$.total").value(49.90));
		// A free line leaves the total as it is: no audit entry. Its version bump is applied when the transaction commits,
		// which this rolled-back test never reaches (LineItemConcurrencyIT proves it on committed rows).
		assertThat(auditCount(order)).isEqualTo(1);
		long afterFree = storedVersion(order);

		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 2))))
				.andExpect(status().isOk());
		assertThat(storedVersion(order)).as("update that changes the total").isEqualTo(afterFree + 1);

		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
				.header("Authorization", adminAuth)).andExpect(status().isOk());
		assertThat(storedVersion(order)).as("delete that changes the total").isEqualTo(afterFree + 2);
	}

	@Test
	void snapshotsThePriceAndKeepsItWhenTheCatalogueChangesLater() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andExpect(status().isCreated());
		addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 2)).andExpect(status().isCreated());

		mockMvc.perform(put("/api/services/{id}", oilChange.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("code", "OIL", "name", "Oil change", "standardHours", 1.5, "price", 500.00,
								"active", true))))
				.andExpect(status().isOk());
		mockMvc.perform(put("/api/parts/{id}", filter.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("sku", "FLT-1", "name", "Oil filter", "purchasePrice", 1.00,
								"salePrice", 99.99, "active", true))))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(75.88))
				.andExpect(jsonPath("$.lineItems[0].unitPrice").value(49.90))
				.andExpect(jsonPath("$.lineItems[1].unitPrice").value(12.99));
		assertThat(storedTotal(order)).isEqualByComparingTo("75.88");
	}

	@Test
	void takesThePartSalePriceAndNeverThePurchasePriceAndKeepsItOutOfEveryBody() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);

		String raw = addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 1))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.lineItems[0].unitPrice").value(12.99))
				.andReturn().getResponse().getContentAsString();

		assertThat(raw).doesNotContain(PURCHASE_PRICE).doesNotContainIgnoringCase("purchase");
		assertThat(jdbc.queryForObject("select unit_price from line_item where work_order_id = ?", BigDecimal.class,
				order.getId())).isEqualByComparingTo("12.99");
	}

	@Test
	void letsAnAdminOverrideThePriceOnAddAndOnUpdate() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		Map<String, Object> fields = line("serviceId", oilChange.getId(), "quantity", 1);
		fields.put("unitPrice", 30);
		JsonNode added = parse(addLine(adminAuth, order, fields).andExpect(status().isCreated())
				.andExpect(jsonPath("$.total").value(30.00)).andReturn());
		long lineId = added.get("lineItems").get(0).get("id").asLong();

		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 2, "unitPrice", 35.5))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(71.00))
				.andExpect(jsonPath("$.lineItems[0].unitPrice").value(35.50));
	}

	@Test
	void keepsEveryMoneyValueInTheJsonAtExactlyTwoDecimals() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		order.setMechanic(mario);
		orders.saveAndFlush(order);
		Map<String, Object> wholeNumbers = line("serviceId", oilChange.getId(), "quantity", 3);
		wholeNumbers.put("unitPrice", 50);

		List<String> bodies = List.of(
				addLine(adminAuth, order, wholeNumbers).andReturn().getResponse().getContentAsString(),
				addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 1)).andReturn().getResponse().getContentAsString(),
				addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 0.5)).andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
						.andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", marioAuth))
						.andReturn().getResponse().getContentAsString(),
				mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
						.andReturn().getResponse().getContentAsString());

		for (String raw : bodies) {
			Matcher matcher = MONEY_FIELD.matcher(raw);
			int found = 0;
			while (matcher.find()) {
				found++;
				assertThat(matcher.group(2)).as("%s in %s", matcher.group(1), raw).matches("-?\\d+\\.\\d{2}");
			}
			assertThat(found).as("money fields found in %s", raw).isGreaterThanOrEqualTo(3);
		}
		assertThat(bodies.get(0)).contains("\"unitPrice\":50.00").contains("\"lineTotal\":150.00")
				.contains("\"quantity\":3.00").contains("\"total\":150.00");
	}

	// the order detail embeds the lines; the lists do not

	@Test
	void embedsTheLinesInTheDetailForStaffAndCustomerAndKeepsThemOutOfTheLists() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		order.setMechanic(mario);
		orders.saveAndFlush(order);
		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andExpect(status().isCreated());
		addLine(marioAuth, order, line("partId", filter.getId(), "quantity", 1)).andExpect(status().isCreated());

		JsonNode forMechanic = parse(mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", marioAuth))
				.andExpect(status().isOk()).andReturn());
		assertThat(forMechanic.get("lineItems").size()).isEqualTo(2);
		assertThat(forMechanic.get("lineItems").get(1).get("performer").get("fullName").asString()).isEqualTo("Mario Mechanic");
		assertThat(forMechanic.get("lineItems").get(1).get("unitPrice").decimalValue()).isEqualByComparingTo("12.99");

		MvcResult forCustomer = mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk()).andReturn();
		JsonNode customerView = parse(forCustomer);
		assertThat(customerView.has("diagnosticNotes")).isFalse();
		assertThat(customerView.get("lineItems").size()).isEqualTo(2);
		assertThat(customerView.get("lineItems").get(1).get("performerName").asString()).isEqualTo("Mario Mechanic");
		assertThat(customerView.get("lineItems").get(1).has("performer")).isFalse();
		assertThat(customerView.get("total").decimalValue()).isEqualByComparingTo("62.89");
		assertThat(customerView.get("outstandingBalance").decimalValue()).isEqualByComparingTo("62.89");
		assertThat(forCustomer.getResponse().getContentAsString()).doesNotContain(PURCHASE_PRICE);

		for (String auth : List.of(adminAuth, marioAuth, aliceAuth)) {
			JsonNode item = parse(mockMvc.perform(get("/api/work-orders").header("Authorization", auth))
					.andExpect(status().isOk()).andReturn()).get("content").get(0);
			assertThat(item.has("lineItems")).isFalse();
			assertThat(item.has("outstandingBalance")).isFalse();
			assertThat(item.get("total").decimalValue()).isEqualByComparingTo("62.89");
		}
		for (String path : List.of("/api/customers/" + alice.getId() + "/work-orders", "/api/vehicles/" + alicesCar.getId() + "/work-orders")) {
			JsonNode item = parse(mockMvc.perform(get(path).header("Authorization", adminAuth))
					.andExpect(status().isOk()).andReturn()).get("content").get(0);
			assertThat(item.has("lineItems")).isFalse();
		}
	}

	@Test
	void showsTheOutstandingBalanceAsTheTotalMinusThePayments() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 2)).andExpect(status().isCreated());
		jdbc.update("insert into user_account (username, password_hash, role, employee_id, enabled) values (?, ?, 'ADMIN', ?, true)",
				"payer-it", "x", adminEmployee.getId());
		Long accountId = jdbc.queryForObject("select id from user_account where username = 'payer-it'", Long.class);
		jdbc.update("insert into payment (work_order_id, amount, recorded_by) values (?, 40.00, ?)", order.getId(), accountId);

		mockMvc.perform(get("/api/work-orders/{id}", order.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(99.80))
				.andExpect(jsonPath("$.outstandingBalance").value(59.80));
	}

	// validation

	@Test
	void rejectsBothOrNeitherOfServiceAndPartWith400() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		Map<String, Object> both = line("serviceId", oilChange.getId(), "quantity", 1);
		both.put("partId", filter.getId());

		for (Map<String, Object> bad : List.of(both, new LinkedHashMap<String, Object>(Map.of("quantity", 1)))) {
			addLine(adminAuth, order, bad)
					.andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
					.andExpect(jsonPath("$.errors[0].field").value("serviceId"));
		}
		assertThat(lines.findAll()).isEmpty();
		assertThat(auditCount(order)).isZero();
	}

	@ParameterizedTest
	@ValueSource(doubles = {0, -1, -0.01})
	void rejectsAQuantityThatIsNotPositiveWith400(double quantity) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);

		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", quantity))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("quantity"));
		addLine(adminAuth, order, line("partId", filter.getId(), "quantity", quantity))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("quantity"));
		assertThat(lines.findAll()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(doubles = {2.5, 0.5, 1.01})
	void rejectsAFractionalServiceQuantityWith400(double quantity) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);

		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", quantity))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("quantity"));
		assertThat(lines.findAll()).isEmpty();
		assertThat(storedTotal(order)).isEqualByComparingTo("0.00");
	}

	@Test
	void acceptsAFractionalPartQuantityAndAServiceQuantityThatDefaultsToOneJob() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);

		addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 1.5)).andExpect(status().isCreated());
		addLine(adminAuth, order, new LinkedHashMap<>(Map.of("serviceId", oilChange.getId()))).andExpect(status().isCreated())
				.andExpect(jsonPath("$.lineItems[1].quantity").value(1.00))
				.andExpect(jsonPath("$.total").value(69.39));
	}

	@Test
	void rejectsMoreThanTwoDecimalsAndAnOverrideOutsideTheRangeWithFieldErrors() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		Map<String, Object> fields = line("partId", filter.getId(), "quantity", 1.234);
		fields.put("unitPrice", -1);
		fields.put("performerId", 0);

		addLine(adminAuth, order, fields)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors.length()").value(3))
				.andExpect(jsonPath("$.errors[0].field").value("performerId"))
				.andExpect(jsonPath("$.errors[1].field").value("quantity"))
				.andExpect(jsonPath("$.errors[2].field").value("unitPrice"));
	}

	@Test
	void rejectsAMalformedBodyAndAMissingQuantityOnUpdate() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);

		mockMvc.perform(post("/api/work-orders/{id}/line-items", order.getId()).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{not json"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "malformed-request"));
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("quantity"));
	}

	@Test
	void rejectsAnInactiveServiceAndAnInactivePartWith409AndAnUnknownOneWith404() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		oilChange.setActive(false);
		filter.setActive(false);
		services.saveAndFlush(oilChange);
		parts.saveAndFlush(filter);

		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		addLine(adminAuth, order, line("partId", filter.getId(), "quantity", 1))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		addLine(adminAuth, order, line("serviceId", 999_999, "quantity", 1))
				.andExpect(status().isNotFound());
		addLine(adminAuth, order, line("partId", 999_999, "quantity", 1))
				.andExpect(status().isNotFound());

		assertThat(lines.findAll()).isEmpty();
		assertThat(storedTotal(order)).isEqualByComparingTo("0.00");
	}

	@Test
	void keepsAnExistingLineOfAnItemThatWasDeactivatedLaterAndStillAllowsChangingItsQuantity() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();
		oilChange.setActive(false);
		services.saveAndFlush(oilChange);

		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 2))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(99.80));
	}

	@Test
	void rejectsATotalBeyondTheColumnSizeWith400AndStoresNothing() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		Map<String, Object> fields = line("serviceId", oilChange.getId(), "quantity", 2);
		fields.put("unitPrice", new BigDecimal("9999999999.99"));

		addLine(adminAuth, order, fields)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("quantity"));
		assertThat(auditCount(order)).isZero();
	}

	// performer

	@Test
	void defaultsThePerformerToTheCallersEmployeeAndAcceptsAnActiveOne() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		Map<String, Object> named = line("serviceId", oilChange.getId(), "quantity", 1);
		named.put("performerId", olga.getId());

		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(jsonPath("$.lineItems[0].performer.id").value(adminEmployee.getId()));
		addLine(adminAuth, order, named)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.lineItems[1].performer.id").value(olga.getId()));
	}

	@Test
	void rejectsAnInactivePerformerWith409AndAnUnknownOneWith404() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		olga.setActive(false);
		employees.saveAndFlush(olga);
		Map<String, Object> inactive = line("serviceId", oilChange.getId(), "quantity", 1);
		inactive.put("performerId", olga.getId());
		Map<String, Object> unknown = line("serviceId", oilChange.getId(), "quantity", 1);
		unknown.put("performerId", 999_999);

		addLine(adminAuth, order, inactive).andExpect(status().isConflict());
		addLine(adminAuth, order, unknown).andExpect(status().isNotFound());

		assertThat(lines.findAll()).isEmpty();
	}

	// edit window

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"READY", "PAID", "CLOSED", "CANCELLED"})
	void rejectsAddUpdateAndDeleteWith409OnceTheOrderIsFrozen(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();
		order.setStatus(status);
		orders.saveAndFlush(order);
		long version = storedVersion(order);

		addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 5))))
				.andExpect(status().isConflict());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth))
				.andExpect(status().isConflict());

		assertThat(lines.count()).isEqualTo(1);
		assertThat(storedTotal(order)).isEqualByComparingTo("49.90");
		assertThat(storedVersion(order)).isEqualTo(version);
		assertThat(auditCount(order)).isEqualTo(1);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD"})
	void letsAnAdminAddUpdateAndDeleteInEveryStatusBeforeReady(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(status);

		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isCreated()).andReturn()).get("lineItems").get(0).get("id").asLong();
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 2))))
				.andExpect(status().isOk());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", adminAuth))
				.andExpect(status().isOk());

		assertThat(storedTotal(order)).isEqualByComparingTo("0.00");
	}

	// roles

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"IN_PROGRESS", "ON_HOLD"})
	void letsTheAssignedMechanicAddUpdateAndDeleteWhileTheWorkIsDone(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(status);
		order.setMechanic(mario);
		orders.saveAndFlush(order);

		long lineId = parse(addLine(marioAuth, order, line("partId", filter.getId(), "quantity", 2))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.lineItems[0].performer.id").value(mario.getId()))
				.andExpect(jsonPath("$.total").value(25.98)).andReturn()).get("lineItems").get(0).get("id").asLong();
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", marioAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 3))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(38.97));
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", marioAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(0.00));

		assertThat(auditCount(order)).isEqualTo(3);
	}

	@ParameterizedTest
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "READY", "PAID", "CLOSED", "CANCELLED"})
	void refusesTheAssignedMechanicWith403OutsideInProgressAndOnHold(WorkOrderStatus status) throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		order.setMechanic(mario);
		orders.saveAndFlush(order);
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();
		order.setStatus(status);
		orders.saveAndFlush(order);

		addLine(marioAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", marioAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 4))))
				.andExpect(status().isForbidden());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", marioAuth))
				.andExpect(status().isForbidden());

		assertThat(lines.count()).isEqualTo(1);
		assertThat(storedTotal(order)).isEqualByComparingTo("49.90");
	}

	@Test
	void refusesAnotherMechanicAndGivesAnUnknownOrderTheSameAnswer() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		order.setMechanic(mario);
		orders.saveAndFlush(order);
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();

		MvcResult foreign = addLine(olgaAuth, order, line("serviceId", oilChange.getId(), "quantity", 1))
				.andExpect(status().isForbidden()).andReturn();
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", olgaAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 4))))
				.andExpect(status().isForbidden());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", olgaAuth))
				.andExpect(status().isForbidden());
		MvcResult unknown = mockMvc.perform(post("/api/work-orders/{id}/line-items", 999_999)
						.header("Authorization", olgaAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(line("serviceId", oilChange.getId(), "quantity", 1))))
				.andExpect(status().isForbidden()).andReturn();

		JsonNode a = parse(foreign);
		JsonNode b = parse(unknown);
		assertThat(a.get("type").asString()).isEqualTo(b.get("type").asString());
		assertThat(a.get("detail").asString()).isEqualTo(b.get("detail").asString());
		assertThat(lines.count()).isEqualTo(1);
		assertThat(storedTotal(order)).isEqualByComparingTo("49.90");
	}

	@Test
	void refusesAMechanicWhoSendsAUnitPriceOnAddAndOnUpdate() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		order.setMechanic(mario);
		orders.saveAndFlush(order);
		long lineId = parse(addLine(marioAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();
		Map<String, Object> priced = line("serviceId", oilChange.getId(), "quantity", 1);
		priced.put("unitPrice", 1);

		addLine(marioAuth, order, priced).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
						.header("Authorization", marioAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 1, "unitPrice", 1))))
				.andExpect(status().isForbidden());

		assertThat(lines.count()).isEqualTo(1);
		assertThat(storedTotal(order)).isEqualByComparingTo("49.90");
	}

	@Test
	void refusesAMechanicWhoNamesAnotherEmployeeAsPerformer() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		order.setMechanic(mario);
		orders.saveAndFlush(order);
		Map<String, Object> other = line("serviceId", oilChange.getId(), "quantity", 1);
		other.put("performerId", olga.getId());
		Map<String, Object> self = line("serviceId", oilChange.getId(), "quantity", 1);
		self.put("performerId", mario.getId());

		addLine(marioAuth, order, other).andExpect(status().isForbidden());
		addLine(marioAuth, order, self).andExpect(status().isCreated());
	}

	@Test
	void refusesACustomerOnEveryEndpointEvenForTheirOwnOrder() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.IN_PROGRESS);
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();

		for (String auth : List.of(aliceAuth, bobAuth)) {
			addLine(auth, order, line("serviceId", oilChange.getId(), "quantity", 1))
					.andExpect(status().isForbidden())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
			mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
							.header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
							.content(body(Map.of("quantity", 4))))
					.andExpect(status().isForbidden());
			mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
							.header("Authorization", auth))
					.andExpect(status().isForbidden());
		}
		assertThat(lines.count()).isEqualTo(1);
		assertThat(storedTotal(order)).isEqualByComparingTo("49.90");
	}

	@Test
	void answers401WithoutAToken() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);

		mockMvc.perform(post("/api/work-orders/{id}/line-items", order.getId()).contentType(MediaType.APPLICATION_JSON)
						.content(body(line("serviceId", oilChange.getId(), "quantity", 1))))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", order.getId(), 1).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 1))))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), 1))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void reportsAnUnknownOrderAsNotFoundForAnAdmin() throws Exception {
		mockMvc.perform(post("/api/work-orders/{id}/line-items", 999_999).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON)
						.content(body(line("serviceId", oilChange.getId(), "quantity", 1))))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", 999_999, 1).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
	}

	// scoping

	@Test
	void answers404AndChangesNothingForALineThatBelongsToAnotherOrder() throws Exception {
		WorkOrder first = seedOrder(WorkOrderStatus.WORK_ORDER);
		WorkOrder second = seedOrder(WorkOrderStatus.WORK_ORDER);
		long foreignLine = parse(addLine(adminAuth, second, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();
		addLine(adminAuth, first, line("partId", filter.getId(), "quantity", 1)).andExpect(status().isCreated());

		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", first.getId(), foreignLine)
						.header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(put("/api/work-orders/{id}/line-items/{lineId}", first.getId(), foreignLine)
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON)
						.content(body(Map.of("quantity", 9))))
				.andExpect(status().isNotFound());

		assertThat(lines.count()).isEqualTo(2);
		assertThat(storedTotal(second)).isEqualByComparingTo("49.90");
		assertThat(storedTotal(first)).isEqualByComparingTo("12.99");
		assertThat(sumOfStoredLineTotals(second)).isEqualByComparingTo("49.90");
	}

	@Test
	void answers404ForALineThatWasAlreadyDeletedSoARepeatedDeleteIsHarmless() throws Exception {
		WorkOrder order = seedOrder(WorkOrderStatus.WORK_ORDER);
		long lineId = parse(addLine(adminAuth, order, line("serviceId", oilChange.getId(), "quantity", 1)).andReturn())
				.get("lineItems").get(0).get("id").asLong();

		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
				.header("Authorization", adminAuth)).andExpect(status().isOk());
		mockMvc.perform(delete("/api/work-orders/{id}/line-items/{lineId}", order.getId(), lineId)
				.header("Authorization", adminAuth)).andExpect(status().isNotFound());

		assertThat(storedTotal(order)).isEqualByComparingTo("0.00");
		assertThat(auditCount(order)).isEqualTo(2);
	}

	// contract

	@Test
	void documentsTheThreeEndpointsAndTheDetailVariants() throws Exception {
		String docs = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();

		JsonNode root = json.readTree(docs);
		String path = "/paths/~1api~1work-orders~1{id}~1line-items";
		assertThat(root.at(path + "/post").isMissingNode()).isFalse();
		assertThat(root.at(path + "~1{lineId}/put").isMissingNode()).isFalse();
		assertThat(root.at(path + "~1{lineId}/delete").isMissingNode()).isFalse();
		assertThat(root.at("/components/schemas/CustomerWorkOrderDetailResponse/properties").has("diagnosticNotes")).isFalse();
		assertThat(root.at("/components/schemas/StaffWorkOrderDetailResponse/properties").has("lineItems")).isTrue();
		assertThat(root.at("/components/schemas/LineItemResponse/properties").propertyNames()
				.stream().anyMatch(name -> name.toLowerCase().contains("purchase"))).isFalse();
		assertThat(root.at("/components/schemas/CustomerLineItemResponse/properties").has("performer")).isFalse();
		assertThat(root.at("/components/schemas/StaffWorkOrderResponse/properties").has("lineItems")).isFalse();
	}

	// helpers

	private ResultActions addLine(String auth, WorkOrder order, Map<String, Object> fields) throws Exception {
		return mockMvc.perform(post("/api/work-orders/{id}/line-items", order.getId()).header("Authorization", auth)
				.contentType(MediaType.APPLICATION_JSON).content(body(fields)));
	}

	private static Map<String, Object> line(String targetKey, Object targetId, String quantityKey, Object quantity) {
		Map<String, Object> fields = new LinkedHashMap<>();
		fields.put(targetKey, targetId);
		fields.put(quantityKey, quantity);
		return fields;
	}

	private WorkOrder seedOrder(WorkOrderStatus status) {
		WorkOrder order = TestData.workOrder(alice, alicesCar, adminEmployee);
		order.setMechanic(mario);
		order.setStatus(status);
		return orders.saveAndFlush(order);
	}

	private BigDecimal storedTotal(WorkOrder order) {
		return jdbc.queryForObject("select total from work_order where id = ?", BigDecimal.class, order.getId());
	}

	private long storedVersion(WorkOrder order) {
		return jdbc.queryForObject("select version from work_order where id = ?", Long.class, order.getId());
	}

	private int auditCount(WorkOrder order) {
		return jdbc.queryForObject("select count(*) from audit_log where entity_type = 'WORK_ORDER' and entity_id = ?",
				Integer.class, order.getId());
	}

	/** The sum of rounded quantity x unit price over the rows in the database, independent of the service's own state. */
	private BigDecimal sumOfStoredLineTotals(WorkOrder order) {
		BigDecimal sum = jdbc.queryForObject(
				"select coalesce(sum(round(quantity * unit_price, 2)), 0) from line_item where work_order_id = ?",
				BigDecimal.class, order.getId());
		return sum;
	}

	private JsonNode parse(MvcResult result) throws Exception {
		return json.readTree(result.getResponse().getContentAsString());
	}

	private String token(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails details = new AccountUserDetails(username, "not-a-real-hash", 9000L + username.length(), role,
				employeeId, customerId, true);
		return "Bearer " + jwtService.issue(details).accessToken();
	}

	private String body(Map<String, Object> fields) {
		return json.writeValueAsString(fields);
	}

}
