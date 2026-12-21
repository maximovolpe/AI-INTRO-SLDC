package com.epam.carrepair.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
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
import com.epam.carrepair.service.workorder.WorkOrderPhotoService;
import com.epam.carrepair.support.ImageFixtures;
import com.epam.carrepair.support.TestData;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Diagnostic notes and work-order photos through the real filter chain, method security, database and a real storage
 * directory. The tests commit their rows (a deleted photo's file is removed only after the commit, which a test-managed
 * transaction never reaches), so they remove everything they create: the logins are real rows because
 * {@code work_order_photo.uploaded_by} is a foreign key, and they are deleted afterwards, so
 * {@code AdminBootstrapRunnerIT} is unaffected. Fixture values (phones, VIN, employee names, logins) are unique to this
 * class. The storage root is a JUnit temp directory with a 2KB limit, emptied before and after every test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.storage.max-file-size=2KB")
class WorkOrderPhotoIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String PHONE = "+34600999401";
	private static final String OTHER_PHONE = "+34600999402";
	private static final String VIN = "WOPH2TEST00000001";
	private static final String ADMIN_NAME = "WoPhoto Admin";
	private static final String MECHANIC_NAME = "WoPhoto Mechanic";
	private static final String OTHER_MECHANIC_NAME = "WoPhoto Other Mechanic";
	private static final String ADMIN_LOGIN = "wophoto-admin";
	private static final String MECHANIC_LOGIN = "wophoto-mechanic";
	private static final long UNKNOWN_ORDER = 987654321L;

	@TempDir
	static Path tempDir;

	@DynamicPropertySource
	static void storageRoot(DynamicPropertyRegistry registry) {
		registry.add("app.storage.root", () -> tempDir.resolve("uploads").toString());
	}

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
	@Autowired
	private WorkOrderPhotoService photoService;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private JdbcTemplate jdbc;

	private Path uploads;
	private Long orderId;
	private Long otherOrderId;
	private String adminAuth;
	private String mechanicAuth;
	private String otherMechanicAuth;
	private String customerAuth;
	private String otherCustomerAuth;

	@BeforeEach
	void seedAnInProgressOrderAndTokens() throws IOException {
		uploads = tempDir.resolve("uploads");
		emptyDirectory(uploads);
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			Employee admin = employees.save(TestData.employee().fullName(ADMIN_NAME).role(Role.ADMIN).build());
			Employee mechanic = employees.save(TestData.employee().fullName(MECHANIC_NAME).build());
			Employee otherMechanic = employees.save(TestData.employee().fullName(OTHER_MECHANIC_NAME).build());
			UserAccount adminAccount = accounts.save(TestData.accountFor(admin, ADMIN_LOGIN));
			UserAccount mechanicAccount = accounts.save(TestData.accountFor(mechanic, MECHANIC_LOGIN));
			Customer customer = customers.save(TestData.customer().fullName("WoPhoto Customer").phone(PHONE).build());
			Customer other = customers.save(TestData.customer().fullName("WoPhoto Other").phone(OTHER_PHONE).build());
			Vehicle vehicle = vehicles.save(TestData.vehicle(customer).vin(VIN).licensePlate("WOPH-001").build());

			WorkOrder order = TestData.workOrder(customer, vehicle, admin);
			order.setMechanic(mechanic);
			order.setStatus(WorkOrderStatus.IN_PROGRESS);
			orderId = orders.saveAndFlush(order).getId();
			WorkOrder otherOrder = TestData.workOrder(customer, vehicle, admin);
			otherOrder.setMechanic(otherMechanic);
			otherOrder.setStatus(WorkOrderStatus.IN_PROGRESS);
			otherOrderId = orders.saveAndFlush(otherOrder).getId();

			adminAuth = bearer(ADMIN_LOGIN, Role.ADMIN, adminAccount.getId(), admin.getId(), null);
			mechanicAuth = bearer(MECHANIC_LOGIN, Role.MECHANIC, mechanicAccount.getId(), mechanic.getId(), null);
			otherMechanicAuth = bearer("wophoto-other", Role.MECHANIC, 990001L, otherMechanic.getId(), null);
			customerAuth = bearer("wophoto-customer", Role.CUSTOMER, 990002L, null, customer.getId());
			otherCustomerAuth = bearer("wophoto-other-customer", Role.CUSTOMER, 990003L, null, other.getId());
		});
	}

	@AfterEach
	void removeRowsAndFiles() throws IOException {
		SecurityContextHolder.clearContext();
		String orderIds = "select id from work_order where vehicle_id in (select id from vehicle where vin = ?)";
		jdbc.update("delete from work_order_photo where work_order_id in (" + orderIds + ")", VIN);
		jdbc.update("delete from audit_log where entity_type = 'WORK_ORDER' and entity_id in (" + orderIds + ")", VIN);
		jdbc.update("delete from work_order where vehicle_id in (select id from vehicle where vin = ?)", VIN);
		jdbc.update("delete from vehicle where vin = ?", VIN);
		jdbc.update("delete from customer where phone in (?, ?)", PHONE, OTHER_PHONE);
		jdbc.update("delete from user_account where username in (?, ?)", ADMIN_LOGIN, MECHANIC_LOGIN);
		jdbc.update("delete from employee where full_name in (?, ?, ?)", ADMIN_NAME, MECHANIC_NAME, OTHER_MECHANIC_NAME);
		emptyDirectory(uploads);
	}

	// the happy path

	@Test
	void letsTheAssignedMechanicSaveNotesAndUploadAPngThenDownloadTheIdenticalBytes() throws Exception {
		mockMvc.perform(notes(orderId, mechanicAuth, "Front brake disc scored"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(orderId))
				.andExpect(jsonPath("$.diagnosticNotes").value("Front brake disc scored"));
		assertThat(notesInTheDatabase()).isEqualTo("Front brake disc scored");

		byte[] png = ImageFixtures.png();
		MvcResult uploaded = upload(orderId, mechanicAuth, "disc.png", "image/png", png)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNumber())
				.andExpect(jsonPath("$.contentType").value("image/png"))
				.andExpect(jsonPath("$.uploadedBy").value(MECHANIC_LOGIN))
				.andExpect(jsonPath("$.uploadedAt").isNotEmpty())
				.andReturn();
		long photoId = photoIdOf(uploaded);

		mockMvc.perform(get("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/png"))
				.andExpect(content().bytes(png))
				.andExpect(header().string("Content-Length", String.valueOf(png.length)))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"));
		List<String> files = storedFiles();
		assertThat(files).hasSize(1);
		assertThat(files.getFirst()).matches("[0-9a-f-]{36}\\.png");
		assertThat(jdbc.queryForObject("select file_path from work_order_photo where id = ?", String.class, photoId))
				.isEqualTo(files.getFirst());
	}

	@Test
	void letsAnAdminUploadListDownloadAndDeleteAndRemovesTheFileAfterTheDelete() throws Exception {
		byte[] jpeg = ImageFixtures.jpeg();
		long photoId = photoIdOf(upload(orderId, adminAuth, "a.jpg", "image/jpeg", jpeg)
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.uploadedBy").value(ADMIN_LOGIN))
				.andReturn());
		mockMvc.perform(get("/api/work-orders/{id}/photos", orderId).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(photoId))
				.andExpect(jsonPath("$.content[0].contentType").value("image/jpeg"));
		mockMvc.perform(get("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(content().bytes(jpeg));
		assertThat(storedFiles()).hasSize(1);

		mockMvc.perform(delete("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());

		assertThat(storedFiles()).isEmpty();
		assertThat(photoRows()).isZero();
		mockMvc.perform(get("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		mockMvc.perform(delete("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
	}

	@Test
	void movesTheOrderVersionOnACommittedUploadAndDelete() throws Exception {
		long before = version();
		long photoId = photoIdOf(upload(orderId, adminAuth, "a.png", "image/png", ImageFixtures.png())
				.andExpect(status().isCreated()).andReturn());
		assertThat(version()).isEqualTo(before + 1);

		mockMvc.perform(delete("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", adminAuth))
				.andExpect(status().isNoContent());
		assertThat(version()).isEqualTo(before + 2);
	}

	// notes

	@Test
	void acceptsNotesOfFourThousandCharactersAndRejectsOneMoreWith400() throws Exception {
		String longest = "n".repeat(4000);
		mockMvc.perform(notes(orderId, mechanicAuth, longest)).andExpect(status().isOk());
		assertThat(notesInTheDatabase()).isEqualTo(longest);

		mockMvc.perform(notes(orderId, mechanicAuth, "n".repeat(4001)))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.errors[0].field").value("notes"));
		assertThat(notesInTheDatabase()).isEqualTo(longest);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"notes\":\"\"}", "{\"notes\":\"   \\n \"}", "{\"notes\":null}", "{}"})
	void clearsTheNotesWithABlankOrMissingText(String body) throws Exception {
		mockMvc.perform(notes(orderId, mechanicAuth, "Something to clear")).andExpect(status().isOk());

		mockMvc.perform(put("/api/work-orders/{id}/diagnostic-notes", orderId).header("Authorization", mechanicAuth)
						.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.diagnosticNotes").value(nullValue()));

		assertThat(notesInTheDatabase()).isNull();
	}

	@Test
	void rejectsAMalformedNotesBodyWith400() throws Exception {
		mockMvc.perform(put("/api/work-orders/{id}/diagnostic-notes", orderId).header("Authorization", adminAuth)
						.contentType(MediaType.APPLICATION_JSON).content("{\"notes\":"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = WorkOrderStatus.class, names = {"PAID", "CLOSED", "CANCELLED"})
	void rejectsNotesAndUploadsWith409OnceTheOrderIsPaidClosedOrCancelled(WorkOrderStatus status) throws Exception {
		mockMvc.perform(notes(orderId, adminAuth, "Before")).andExpect(status().isOk());
		setStatus(status);

		for (String auth : List.of(adminAuth, mechanicAuth)) {
			mockMvc.perform(notes(orderId, auth, "After"))
					.andExpect(status().isConflict())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"))
					.andExpect(jsonPath("$.detail").value(containsString(status.name())));
			upload(orderId, auth, "late.png", "image/png", ImageFixtures.png())
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		}

		assertThat(notesInTheDatabase()).isEqualTo("Before");
		assertThat(storedFiles()).isEmpty();
		assertThat(photoRows()).isZero();
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = WorkOrderStatus.class, names = {"APPOINTMENT", "WORK_ORDER", "IN_PROGRESS", "ON_HOLD", "READY"})
	void acceptsNotesFromTheAssignedMechanicInEveryStatusBeforePaid(WorkOrderStatus status) throws Exception {
		setStatus(status);

		mockMvc.perform(notes(orderId, mechanicAuth, "Noted in " + status)).andExpect(status().isOk());

		assertThat(notesInTheDatabase()).isEqualTo("Noted in " + status);
	}

	@Test
	void keepsTheNotesOutOfWhatTheCustomerSees() throws Exception {
		mockMvc.perform(notes(orderId, mechanicAuth, "Private finding 4711")).andExpect(status().isOk());

		String body = mockMvc.perform(get("/api/work-orders/{id}", orderId).header("Authorization", customerAuth))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		assertThat(body).doesNotContain("diagnosticNotes").doesNotContain("Private finding 4711");
	}

	// access

	@Test
	void refusesAnotherMechanicOnEveryEndpointAndChangesNothing() throws Exception {
		mockMvc.perform(notes(orderId, mechanicAuth, "Mine")).andExpect(status().isOk());
		long photoId = photoIdOf(upload(orderId, mechanicAuth, "a.png", "image/png", ImageFixtures.png())
				.andExpect(status().isCreated()).andReturn());

		for (RequestBuilder request : everyEndpoint(orderId, photoId, otherMechanicAuth)) {
			mockMvc.perform(request)
					.andExpect(status().isForbidden())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		}

		assertThat(notesInTheDatabase()).isEqualTo("Mine");
		assertThat(storedFiles()).hasSize(1);
		assertThat(photoRows()).isEqualTo(1);
	}

	@Test
	void refusesTheCustomerOfTheOrderAndAnyOtherCustomerOnEveryNotesAndPhotoEndpoint() throws Exception {
		mockMvc.perform(notes(orderId, mechanicAuth, "Mine")).andExpect(status().isOk());
		long photoId = photoIdOf(upload(orderId, mechanicAuth, "a.png", "image/png", ImageFixtures.png())
				.andExpect(status().isCreated()).andReturn());

		for (String auth : List.of(customerAuth, otherCustomerAuth)) {
			for (RequestBuilder request : everyEndpoint(orderId, photoId, auth)) {
				mockMvc.perform(request)
						.andExpect(status().isForbidden())
						.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
						.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
			}
		}

		assertThat(notesInTheDatabase()).isEqualTo("Mine");
		assertThat(storedFiles()).hasSize(1);
		assertThat(photoRows()).isEqualTo(1);
	}

	@Test
	void answers401WithoutATokenOnEveryEndpoint() throws Exception {
		for (RequestBuilder request : everyEndpoint(orderId, 1L, null)) {
			mockMvc.perform(request)
					.andExpect(status().isUnauthorized())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
		}

		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void refusesTheAssignedMechanicADeleteAndKeepsThePhoto() throws Exception {
		long photoId = photoIdOf(upload(orderId, mechanicAuth, "a.png", "image/png", ImageFixtures.png())
				.andExpect(status().isCreated()).andReturn());

		mockMvc.perform(delete("/api/work-orders/{id}/photos/{photoId}", orderId, photoId).header("Authorization", mechanicAuth))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));

		assertThat(storedFiles()).hasSize(1);
		assertThat(photoRows()).isEqualTo(1);
	}

	@Test
	void answers404ToAnAdminAndTheSame403AsForAForeignOrderToAMechanicForAnUnknownOrder() throws Exception {
		for (RequestBuilder request : everyEndpoint(UNKNOWN_ORDER, 1L, adminAuth)) {
			mockMvc.perform(request)
					.andExpect(status().isNotFound())
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		}

		String foreign = mockMvc.perform(get("/api/work-orders/{id}/photos", otherOrderId)
						.header("Authorization", mechanicAuth).header("X-Request-Id", "same-request"))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString()
				.replace(String.valueOf(otherOrderId), "ID");
		String unknown = mockMvc.perform(get("/api/work-orders/{id}/photos", UNKNOWN_ORDER)
						.header("Authorization", mechanicAuth).header("X-Request-Id", "same-request"))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString()
				.replace(String.valueOf(UNKNOWN_ORDER), "ID");
		assertThat(foreign).isEqualTo(unknown);
		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void doesNotServeOrDeleteAPhotoThroughAnotherOrder() throws Exception {
		long foreignPhoto = photoIdOf(upload(otherOrderId, adminAuth, "a.png", "image/png", ImageFixtures.png())
				.andExpect(status().isCreated()).andReturn());

		mockMvc.perform(get("/api/work-orders/{id}/photos/{photoId}", orderId, foreignPhoto).header("Authorization", mechanicAuth))
				.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/work-orders/{id}/photos/{photoId}", orderId, foreignPhoto).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());

		assertThat(storedFiles()).hasSize(1);
		assertThat(photoRows()).isEqualTo(1);
	}

	// paging

	@Test
	void pagesThePhotoListNewestFirstWithTheMetadata() throws Exception {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			ids.add(photoIdOf(upload(orderId, mechanicAuth, "p" + i + ".png", "image/png", ImageFixtures.png())
					.andExpect(status().isCreated()).andReturn()));
		}

		mockMvc.perform(get("/api/work-orders/{id}/photos", orderId).param("page", "1").param("size", "2")
						.header("Authorization", mechanicAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(1))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalElements").value(5))
				.andExpect(jsonPath("$.totalPages").value(3))
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].id").value(ids.get(2)))
				.andExpect(jsonPath("$.content[1].id").value(ids.get(1)));
		mockMvc.perform(get("/api/work-orders/{id}/photos", orderId).param("page", "0").param("size", "2")
						.param("sort", "uploadedAt,asc").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.content[0].id").value(ids.get(0)))
				.andExpect(jsonPath("$.content[1].id").value(ids.get(1)));
		mockMvc.perform(get("/api/work-orders/{id}/photos", orderId).param("size", "500").header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.size").value(100))
				.andExpect(jsonPath("$.totalElements").value(5));
		mockMvc.perform(get("/api/work-orders/{id}/photos", otherOrderId).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(0));
	}

	@ParameterizedTest
	@ValueSource(strings = {"size=0", "page=-1", "sort=filePath", "sort=uploadedAt,sideways"})
	void rejectsInvalidPagingAndSortParametersWith400(String query) throws Exception {
		mockMvc.perform(get("/api/work-orders/{id}/photos?" + query, orderId).header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	// invalid uploads

	@Test
	void rejectsTextNamedLikeAnImageAs400ProblemAndStoresNothing() throws Exception {
		upload(orderId, mechanicAuth, "photo.png", "image/png", "just some text".getBytes(StandardCharsets.UTF_8))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.errors[0].field").value("file"));

		assertThat(storedFiles()).isEmpty();
		assertThat(photoRows()).isZero();
	}

	@Test
	void rejectsHtmlAnEmptyFileAndAMissingPartWith400() throws Exception {
		upload(orderId, adminAuth, "x.png", "image/png",
				"<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"));
		upload(orderId, adminAuth, "empty.png", "image/png", new byte[0])
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("file"));
		mockMvc.perform(MockMvcRequestBuilders.multipart("/api/work-orders/{id}/photos", orderId)
						.header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		assertThat(storedFiles()).isEmpty();
		assertThat(photoRows()).isZero();
	}

	@Test
	void rejectsAFilePastTheSizeLimitAsAProblemAndStoresNothing() throws Exception {
		upload(orderId, mechanicAuth, "big.png", "image/png", ImageFixtures.pngOfSize(2 * 1024 + 1))
				.andExpect(status().isPayloadTooLarge())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "payload-too-large"))
				.andExpect(jsonPath("$.status").value(413));

		assertThat(storedFiles()).isEmpty();
		assertThat(photoRows()).isZero();
		upload(orderId, mechanicAuth, "ok.png", "image/png", ImageFixtures.pngOfSize(2 * 1024))
				.andExpect(status().isCreated());
	}

	// failure between the file write and the commit

	@Test
	void removesTheNewFileWhenTheTransactionFailsAfterTheFileWasWritten() {
		SecurityContextHolder.getContext().setAuthentication(authentication(mechanicAuth, "ROLE_MECHANIC"));

		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			photoService.upload(orderId, new ByteArrayInputStream(ImageFixtures.png()));
			assertThat(storedFiles()).as("the file exists before the outcome is known").hasSize(1);
			throw new IllegalStateException("simulated failure before the commit");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(storedFiles()).isEmpty();
		assertThat(photoRows()).isZero();
	}

	// helpers

	private List<RequestBuilder> everyEndpoint(Long order, Long photoId, String authorization) {
		List<AbstractMockHttpServletRequestBuilder<?>> requests = List.of(
				put("/api/work-orders/{id}/diagnostic-notes", order).contentType(MediaType.APPLICATION_JSON)
						.content("{\"notes\":\"x\"}"),
				MockMvcRequestBuilders.multipart("/api/work-orders/{id}/photos", order)
						.file(new MockMultipartFile("file", "a.png", "image/png", ImageFixtures.png())),
				get("/api/work-orders/{id}/photos", order),
				get("/api/work-orders/{id}/photos/{photoId}", order, photoId),
				delete("/api/work-orders/{id}/photos/{photoId}", order, photoId));
		List<RequestBuilder> withAuth = new ArrayList<>();
		for (AbstractMockHttpServletRequestBuilder<?> request : requests) {
			if (authorization != null) {
				request.header("Authorization", authorization);
			}
			withAuth.add(request);
		}
		return withAuth;
	}

	private MockHttpServletRequestBuilder notes(Long order, String authorization, String text) {
		String json = "{\"notes\":\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
		return put("/api/work-orders/{id}/diagnostic-notes", order).header("Authorization", authorization)
				.contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private ResultActions upload(Long order, String authorization, String fileName, String declaredType, byte[] bytes)
			throws Exception {
		MockMultipartHttpServletRequestBuilder request = MockMvcRequestBuilders.multipart("/api/work-orders/{id}/photos", order)
				.file(new MockMultipartFile("file", fileName, declaredType, bytes));
		if (authorization != null) {
			request.header("Authorization", authorization);
		}
		return mockMvc.perform(request);
	}

	private static long photoIdOf(MvcResult result) throws IOException {
		Number id = JsonPath.read(result.getResponse().getContentAsString(), "$.id");
		return id.longValue();
	}

	private String bearer(String username, Role role, Long accountId, Long employeeId, Long customerId) {
		AccountUserDetails account = new AccountUserDetails(username, "not-a-real-hash", accountId, role, employeeId,
				customerId, true);
		return "Bearer " + jwtService.issue(account).accessToken();
	}

	private JwtAuthenticationToken authentication(String authorization, String authority) {
		return new JwtAuthenticationToken(jwtService.parse(authorization.substring("Bearer ".length())),
				List.of(new SimpleGrantedAuthority(authority)));
	}

	private void setStatus(WorkOrderStatus status) {
		jdbc.update("update work_order set status = ? where id = ?", status.name(), orderId);
	}

	private String notesInTheDatabase() {
		return jdbc.queryForObject("select diagnostic_notes from work_order where id = ?", String.class, orderId);
	}

	private long version() {
		return jdbc.queryForObject("select version from work_order where id = ?", Long.class, orderId);
	}

	private int photoRows() {
		String orderIds = "select id from work_order where vehicle_id in (select id from vehicle where vin = ?)";
		return jdbc.queryForObject("select count(*) from work_order_photo where work_order_id in (" + orderIds + ")",
				Integer.class, VIN);
	}

	private List<String> storedFiles() {
		if (!Files.exists(uploads)) {
			return List.of();
		}
		try (Stream<Path> entries = Files.list(uploads)) {
			return entries.map(path -> path.getFileName().toString()).sorted().toList();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static void emptyDirectory(Path directory) throws IOException {
		if (!Files.exists(directory)) {
			return;
		}
		List<Path> all = new ArrayList<>();
		try (Stream<Path> walk = Files.walk(directory)) {
			walk.sorted(Comparator.reverseOrder()).forEach(all::add);
		}
		for (Path path : all) {
			if (!path.equals(directory)) {
				Files.deleteIfExists(path);
			}
		}
	}

}
