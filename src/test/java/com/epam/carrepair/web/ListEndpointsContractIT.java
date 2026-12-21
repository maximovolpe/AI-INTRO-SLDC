package com.epam.carrepair.web;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.EmployeeRepository;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The list and input contract of the whole API (AC-9, BE-7): every collection GET answers with the {@code PageResponse}
 * envelope ({@code content, page, size, totalElements, totalPages}), caps the page size at 100 and rejects invalid
 * paging with an RFC 7807 problem that names the parameter; the only unpaged collection is the bounded
 * {@code allowed-transitions} list. Every operation that takes a JSON body answers a malformed body and an invalid body
 * with a problem (and names each invalid field); every upload answers a missing file with a problem.
 *
 * <p>The tables below are checked against {@code /v3/api-docs} so that a new collection endpoint or a new body endpoint
 * cannot be added without being judged here. Calls are made as ADMIN (who may call everything), so a failure is about
 * the contract and never about access. {@code @Transactional}: nothing is committed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ListEndpointsContractIT {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** The only collection that is returned whole: at most one entry per state-machine edge out of a status. */
	private static final Set<String> UNPAGED_COLLECTIONS = Set.of("GET /api/work-orders/{id}/allowed-transitions");

	record Fixture(long customer, long vehicle, long order) {
	}

	record Paged(String operation, Function<Fixture, MockHttpServletRequestBuilder> request, boolean sortable,
			List<String> pages) {
	}

	record Body(String operation, Function<Fixture, MockHttpServletRequestBuilder> request, String invalidBody,
			Set<String> invalidFields) {
	}

	private static final List<Paged> PAGED = List.of(
			paged("GET /api/customers", f -> get("/api/customers"), true),
			paged("GET /api/customers/{id}/work-orders", f -> get("/api/customers/{id}/work-orders", f.customer()), true),
			paged("GET /api/employees", f -> get("/api/employees"), true),
			paged("GET /api/vehicles", f -> get("/api/vehicles"), true),
			paged("GET /api/vehicles/{id}/work-orders", f -> get("/api/vehicles/{id}/work-orders", f.vehicle()), true),
			paged("GET /api/services", f -> get("/api/services"), true),
			paged("GET /api/parts", f -> get("/api/parts"), true),
			paged("GET /api/work-orders", f -> get("/api/work-orders"), true),
			paged("GET /api/work-orders/{id}/payments", f -> get("/api/work-orders/{id}/payments", f.order()), true),
			paged("GET /api/work-orders/{id}/photos", f -> get("/api/work-orders/{id}/photos", f.order()), true),
			paged("GET /api/audit-log", f -> get("/api/audit-log"), true),
			new Paged("GET /api/search", f -> get("/api/search").param("q", "Contract"), false,
					List.of("customers", "vehicles")));

	private static final List<Body> BODIES = List.of(
			body("POST /api/auth/login", f -> post("/api/auth/login"), "{}", "password", "username"),
			body("POST /api/customers", f -> post("/api/customers"), "{}", "fullName", "phone"),
			body("PUT /api/customers/{id}", f -> put("/api/customers/{id}", f.customer()),
					"{\"fullName\":\"x\",\"phone\":\"not a phone\",\"email\":\"no-at-sign\"}", "email", "phone"),
			body("POST /api/customers/{id}/account", f -> post("/api/customers/{id}/account", f.customer()), "{}",
					"password", "username"),
			body("PUT /api/customers/{id}/account", f -> put("/api/customers/{id}/account", f.customer()), "{}", "enabled"),
			body("POST /api/employees", f -> post("/api/employees"), "{}", "fullName", "hourlyRate", "role"),
			body("PUT /api/employees/{id}", f -> put("/api/employees/{id}", 1L), "{}", "active", "fullName", "hourlyRate",
					"role"),
			body("POST /api/employees/{id}/account", f -> post("/api/employees/{id}/account", 1L),
					"{\"username\":\"ab\",\"password\":\"short\"}", "password", "username"),
			body("PUT /api/employees/{id}/account", f -> put("/api/employees/{id}/account", 1L), "{}", "enabled"),
			body("POST /api/vehicles", f -> post("/api/vehicles"), "{}", "customerId", "licensePlate", "make", "mileage",
					"model", "vin"),
			body("PUT /api/vehicles/{id}", f -> put("/api/vehicles/{id}", f.vehicle()),
					"{\"customerId\":1,\"make\":\"Seat\",\"model\":\"Ibiza\",\"vin\":\"TOO-SHORT\",\"licensePlate\":\"X\","
							+ "\"mileage\":-1}", "mileage", "vin"),
			body("POST /api/services", f -> post("/api/services"), "{}", "code", "name", "price", "standardHours"),
			body("PUT /api/services/{id}", f -> put("/api/services/{id}", 1L),
					"{\"code\":\"A B\",\"name\":\"n\",\"standardHours\":0,\"price\":-1,\"active\":true}", "code", "price",
					"standardHours"),
			body("POST /api/parts", f -> post("/api/parts"), "{}", "name", "purchasePrice", "salePrice", "sku"),
			body("PUT /api/parts/{id}", f -> put("/api/parts/{id}", 1L),
					"{\"sku\":\"P-1\",\"name\":\"n\",\"purchasePrice\":1.001,\"salePrice\":-2,\"active\":true}",
					"purchasePrice", "salePrice"),
			body("POST /api/work-orders", f -> post("/api/work-orders"), "{}", "customerId", "vehicleId"),
			body("PUT /api/work-orders/{id}", f -> put("/api/work-orders/{id}", f.order()), "{\"mechanicId\":-5}",
					"mechanicId"),
			body("POST /api/work-orders/{id}/line-items", f -> post("/api/work-orders/{id}/line-items", f.order()),
					"{\"serviceId\":1,\"quantity\":0}", "quantity"),
			body("PUT /api/work-orders/{id}/line-items/{lineId}", f -> put("/api/work-orders/{id}/line-items/{lineId}",
					f.order(), 1L), "{}", "quantity"),
			body("POST /api/work-orders/{id}/payments", f -> post("/api/work-orders/{id}/payments", f.order()), "{}",
					"amount"),
			body("PUT /api/work-orders/{id}/payments/{paymentId}", f -> put("/api/work-orders/{id}/payments/{paymentId}",
					f.order(), 1L), "{\"amount\":0}", "amount"),
			body("POST /api/work-orders/{id}/transitions", f -> post("/api/work-orders/{id}/transitions", f.order()), "{}",
					"to"),
			body("PUT /api/work-orders/{id}/diagnostic-notes", f -> put("/api/work-orders/{id}/diagnostic-notes",
					f.order()), "{\"notes\":\"" + "x".repeat(4001) + "\"}", "notes"));

	private static final Map<String, Function<Fixture, AbstractMockHttpServletRequestBuilder<?>>> UPLOADS = Map.of(
			"PUT /api/vehicles/{id}/photo", f -> multipart(HttpMethod.PUT, "/api/vehicles/{id}/photo", f.vehicle()),
			"POST /api/work-orders/{id}/photos", f -> multipart("/api/work-orders/{id}/photos", f.order()));

	@Autowired
	private MockMvc mockMvc;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private EmployeeRepository employees;
	@Autowired
	private UserAccountRepository accounts;
	@Autowired
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private WorkOrderRepository orders;

	private Fixture fixture;
	private String admin;

	@BeforeEach
	void seedACustomerWithAVehicleAndAnOrder() {
		Employee adminEmployee = employees.save(TestData.employee().fullName("Contract Admin").role(Role.ADMIN).build());
		UserAccount adminAccount = accounts.save(TestData.accountFor(adminEmployee, "contract-admin"));
		Customer customer = customers.save(TestData.customer().fullName("Contract Customer").phone("+34614000001").build());
		Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin("CNTRC000000000001").licensePlate("CN-0001").build());
		WorkOrder order = orders.saveAndFlush(TestData.workOrder(customer, vehicle, adminEmployee));
		fixture = new Fixture(customer.getId(), vehicle.getId(), order.getId());
		AccountUserDetails details = new AccountUserDetails("contract-admin", "not-a-real-hash", adminAccount.getId(),
				Role.ADMIN, adminEmployee.getId(), null, true);
		admin = "Bearer " + jwtService.issue(details).accessToken();
	}

	// the tables against the API description

	@Test
	void pagesEveryCollectionOfTheApiDescriptionExceptTheAllowedTransitions() throws Exception {
		JsonNode docs = apiDocs();
		Set<String> paged = new TreeSet<>();
		Set<String> unpaged = new TreeSet<>();
		Set<String> sortable = new TreeSet<>();
		for (Map.Entry<String, JsonNode> path : docs.get("paths").properties()) {
			JsonNode operation = path.getValue().get("get");
			if (operation == null) {
				continue;
			}
			String name = "GET " + path.getKey();
			JsonNode schema = successSchema(operation);
			Set<String> parameters = parameterNames(operation);
			if (schema != null && "array".equals(text(schema.get("type")))) {
				unpaged.add(name);
			}
			else if (schema != null && isPageOrPages(docs, schema)) {
				paged.add(name);
				assertThat(parameters).as(name).contains("page", "size");
			}
			else {
				assertThat(parameters).as("%s takes paging parameters but is not a page", name).doesNotContain("page", "size");
			}
			if (parameters.contains("sort")) {
				sortable.add(name);
			}
		}

		assertThat(unpaged).isEqualTo(UNPAGED_COLLECTIONS);
		assertThat(paged).isEqualTo(PAGED.stream().map(Paged::operation).collect(Collectors.toCollection(TreeSet::new)));
		assertThat(sortable).isEqualTo(PAGED.stream().filter(Paged::sortable).map(Paged::operation)
				.collect(Collectors.toCollection(TreeSet::new)));
	}

	@Test
	void judgesTheInputOfEveryOperationThatTakesABody() throws Exception {
		Set<String> json = new TreeSet<>();
		Set<String> uploads = new TreeSet<>();
		for (Map.Entry<String, JsonNode> path : apiDocs().get("paths").properties()) {
			for (Map.Entry<String, JsonNode> operation : path.getValue().properties()) {
				JsonNode content = operation.getValue().path("requestBody").path("content");
				String name = operation.getKey().toUpperCase() + " " + path.getKey();
				if (content.has(MediaType.APPLICATION_JSON_VALUE)) {
					json.add(name);
				}
				if (content.has(MediaType.MULTIPART_FORM_DATA_VALUE)) {
					uploads.add(name);
				}
			}
		}

		assertThat(json).isEqualTo(BODIES.stream().map(Body::operation).collect(Collectors.toCollection(TreeSet::new)));
		assertThat(uploads).isEqualTo(new TreeSet<>(UPLOADS.keySet()));
	}

	// pagination

	static Stream<String> pagedOperations() {
		return PAGED.stream().map(Paged::operation);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("pagedOperations")
	void answersWithThePageEnvelopeAndCapsTheSizeAtOneHundred(String operation) throws Exception {
		Paged paged = paged(operation);

		JsonNode defaults = perform(paged.request().apply(fixture), 200);
		JsonNode capped = perform(paged.request().apply(fixture).param("size", "1000"), 200);

		for (String page : paged.pages()) {
			assertEnvelope(page == null ? defaults : defaults.get(page), 0, 20);
			assertEnvelope(page == null ? capped : capped.get(page), 0, 100);
		}
	}

	static Stream<Arguments> invalidPaging() {
		return PAGED.stream().flatMap(paged -> {
			List<Arguments> cases = new ArrayList<>(List.of(
					Arguments.of(paged.operation(), "page", "-1"),
					Arguments.of(paged.operation(), "page", "abc"),
					Arguments.of(paged.operation(), "size", "0"),
					Arguments.of(paged.operation(), "size", "-5")));
			if (paged.sortable()) {
				cases.add(Arguments.of(paged.operation(), "sort", "noSuchField"));
				cases.add(Arguments.of(paged.operation(), "sort", "id,sideways"));
			}
			return cases.stream();
		});
	}

	@ParameterizedTest(name = "{0} {1}={2}")
	@MethodSource("invalidPaging")
	void rejectsInvalidPagingWithAProblemNamingTheParameter(String operation, String parameter, String value)
			throws Exception {
		JsonNode problem = perform(paged(operation).request().apply(fixture).param(parameter, value), 400);

		assertThat(problem.get("status").asInt()).isEqualTo(400);
		assertThat(problem.get("type").asString()).startsWith(URN_PREFIX);
		if (problem.has("errors")) {
			assertThat(problem.get("errors").get(0).get("field").asString()).isEqualTo(parameter);
		}
		else {
			assertThat(problem.get("detail").asString()).contains(parameter);
		}
	}

	@Test
	void returnsTheAllowedTransitionsAsABoundedPlainList() throws Exception {
		JsonNode allowed = perform(get("/api/work-orders/{id}/allowed-transitions", fixture.order()), 200);

		assertThat(allowed.isArray()).isTrue();
		assertThat(allowed.size()).isPositive().isLessThanOrEqualTo(new WorkOrderStateMachine().rules().size());
	}

	// bodies

	static Stream<String> bodyOperations() {
		return BODIES.stream().map(Body::operation);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("bodyOperations")
	void rejectsAMalformedJsonBodyAsAProblem(String operation) throws Exception {
		Body body = body(operation);

		JsonNode problem = perform(body.request().apply(fixture).contentType(MediaType.APPLICATION_JSON)
				.content("{\"unterminated"), 400);

		assertThat(problem.get("type").asString()).isEqualTo(URN_PREFIX + "malformed-request");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("bodyOperations")
	void rejectsAnInvalidBodyWithAProblemThatListsEachInvalidFieldOnce(String operation) throws Exception {
		Body body = body(operation);

		JsonNode problem = perform(body.request().apply(fixture).contentType(MediaType.APPLICATION_JSON)
				.content(body.invalidBody()), 400);

		assertThat(problem.get("type").asString()).isEqualTo(URN_PREFIX + "validation-error");
		List<String> fields = new ArrayList<>();
		problem.get("errors").forEach(error -> {
			fields.add(error.get("field").asString());
			assertThat(error.get("message").asString()).isNotBlank();
		});
		assertThat(fields).doesNotHaveDuplicates();
		assertThat(new TreeSet<>(fields)).isEqualTo(body.invalidFields());
	}

	static Stream<String> uploadOperations() {
		return UPLOADS.keySet().stream().sorted();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("uploadOperations")
	void rejectsAnUploadWithoutTheFileAsAProblem(String operation) throws Exception {
		JsonNode problem = perform(UPLOADS.get(operation).apply(fixture), 400);

		assertThat(problem.get("type").asString()).startsWith(URN_PREFIX);
		assertThat(problem.get("status").asInt()).isEqualTo(400);
	}

	// helpers

	private static Paged paged(String operation, Function<Fixture, MockHttpServletRequestBuilder> request,
			boolean sortable) {
		return new Paged(operation, request, sortable, Collections.singletonList(null));
	}

	private static Body body(String operation, Function<Fixture, MockHttpServletRequestBuilder> request,
			String invalidBody, String... invalidFields) {
		return new Body(operation, request, invalidBody, new TreeSet<>(List.of(invalidFields)));
	}

	private static Paged paged(String operation) {
		return PAGED.stream().filter(paged -> paged.operation().equals(operation)).findFirst().orElseThrow();
	}

	private static Body body(String operation) {
		return BODIES.stream().filter(body -> body.operation().equals(operation)).findFirst().orElseThrow();
	}

	private JsonNode perform(AbstractMockHttpServletRequestBuilder<?> request, int expectedStatus) throws Exception {
		MvcResult result = mockMvc.perform(request.header("Authorization", admin)).andReturn();
		String content = result.getResponse().getContentAsString();
		assertThat(result.getResponse().getStatus()).as(content).isEqualTo(expectedStatus);
		if (expectedStatus >= 400) {
			assertThat(result.getResponse().getContentType()).startsWith(PROBLEM_JSON);
		}
		return JSON.readTree(content);
	}

	private static void assertEnvelope(JsonNode page, int number, int size) {
		assertThat(page.propertyNames()).containsExactlyInAnyOrder("content", "page", "size", "totalElements",
				"totalPages");
		assertThat(page.get("content").isArray()).isTrue();
		assertThat(page.get("page").asInt()).isEqualTo(number);
		assertThat(page.get("size").asInt()).isEqualTo(size);
		assertThat(page.get("totalElements").asLong()).isGreaterThanOrEqualTo(page.get("content").size());
		assertThat(page.get("totalPages").isIntegralNumber()).isTrue();
	}

	private JsonNode apiDocs() throws Exception {
		MvcResult result = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
		return JSON.readTree(result.getResponse().getContentAsString());
	}

	private static JsonNode successSchema(JsonNode operation) {
		JsonNode ok = operation.path("responses").path("200").path("content");
		Iterator<JsonNode> media = ok.values().iterator();
		return media.hasNext() ? media.next().get("schema") : null;
	}

	/** A {@code PageResponse...} schema, or an object whose every property is one (the search answer). */
	private static boolean isPageOrPages(JsonNode docs, JsonNode schema) {
		String name = schemaName(schema);
		if (name == null) {
			return false;
		}
		if (name.startsWith("PageResponse")) {
			return true;
		}
		JsonNode properties = docs.path("components").path("schemas").path(name).path("properties");
		if (properties.isEmpty()) {
			return false;
		}
		for (JsonNode property : properties.values()) {
			String propertyName = schemaName(property);
			if (propertyName == null || !propertyName.startsWith("PageResponse")) {
				return false;
			}
		}
		return true;
	}

	private static String schemaName(JsonNode schema) {
		String ref = text(schema.get("$ref"));
		return ref == null ? null : ref.substring(ref.lastIndexOf('/') + 1);
	}

	private static Set<String> parameterNames(JsonNode operation) {
		Set<String> names = new TreeSet<>();
		operation.path("parameters").forEach(parameter -> names.add(parameter.get("name").asString()));
		return names;
	}

	private static String text(JsonNode node) {
		return node == null || node.isNull() ? null : node.asString();
	}

}
