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
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.CustomerRepository;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.service.VehiclePhotoService;
import com.epam.carrepair.support.ImageFixtures;
import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Photos against a real storage directory. The tests commit their rows (a replaced file is only removed after the
 * commit, which a test-managed transaction never reaches), so they delete what they create. They issue their tokens
 * directly from {@link JwtService}: the API validates tokens from their claims alone, and no login row is committed,
 * which {@code AdminBootstrapRunnerIT} would trip over. The storage root is a JUnit temp directory with a small size
 * limit, and every test starts with it empty.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "app.storage.max-file-size=2KB")
class VehiclePhotoIT {

	private static final String URN_PREFIX = "urn:car-repair:problem:";
	private static final String VIN_A = "JTDKN3DU0A0009001";
	private static final String VIN_B = "JTDKN3DU0A0009002";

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
	private CustomerRepository customers;
	@Autowired
	private VehicleRepository vehicles;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private VehiclePhotoService photoService;

	private Path uploads;
	private Customer alice;
	private Customer bob;
	private Vehicle aliceCar;
	private String adminAuth;
	private String aliceAuth;
	private String bobAuth;
	private String mechanicAuth;

	@BeforeEach
	void createCustomersAVehicleAndTokens() throws IOException {
		uploads = tempDir.resolve("uploads");
		emptyDirectory(uploads);
		alice = customers.save(TestData.customer().fullName("Photo Alice").phone("+34600990001").build());
		bob = customers.save(TestData.customer().fullName("Photo Bob").phone("+34600990002").build());
		aliceCar = vehicles.save(TestData.vehicle(alice).vin(VIN_A).build());
		adminAuth = bearer("photo-admin", Role.ADMIN, 9001L, null);
		aliceAuth = bearer("photo-alice", Role.CUSTOMER, null, alice.getId());
		bobAuth = bearer("photo-bob", Role.CUSTOMER, null, bob.getId());
		mechanicAuth = bearer("photo-mechanic", Role.MECHANIC, 9002L, null);
	}

	@AfterEach
	void removeRowsAndFiles() throws IOException {
		SecurityContextHolder.clearContext();
		jdbc.update("delete from vehicle where customer_id in (?, ?)", alice.getId(), bob.getId());
		jdbc.update("delete from customer where id in (?, ?)", alice.getId(), bob.getId());
		emptyDirectory(uploads);
	}

	// the happy path

	@Test
	void letsAnAdminUploadAPngAndDownloadTheIdenticalBytesWithTheRightContentType() throws Exception {
		byte[] png = ImageFixtures.png();

		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", png).andExpect(status().isNoContent());

		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/png"))
				.andExpect(content().bytes(png))
				.andExpect(header().string("Content-Length", String.valueOf(png.length)));
		List<String> files = storedFiles();
		assertThat(files).hasSize(1);
		assertThat(files.getFirst()).matches("[0-9a-f-]{36}\\.png");
		assertThat(photoPathOf(aliceCar)).isEqualTo(files.getFirst());
	}

	@Test
	void servesAnImageWithHeadersThatStopABrowserFromRunningItAsAnythingElse() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());

		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"))
				.andExpect(header().string("Content-Disposition", "inline"));
	}

	@Test
	void storesAndServesJpegAndWebpWithTheirOwnContentTypes() throws Exception {
		upload(aliceCar.getId(), adminAuth, "a.jpg", "image/jpeg", ImageFixtures.jpeg()).andExpect(status().isNoContent());
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(content().contentType("image/jpeg"))
				.andExpect(content().bytes(ImageFixtures.jpeg()));

		upload(aliceCar.getId(), adminAuth, "a.webp", "image/webp", ImageFixtures.webp()).andExpect(status().isNoContent());
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(content().contentType("image/webp"))
				.andExpect(content().bytes(ImageFixtures.webp()));
	}

	@Test
	void decidesTheTypeFromTheBytesAndNotFromTheDeclaredContentTypeOrFileName() throws Exception {
		upload(aliceCar.getId(), adminAuth, "page.html", "text/html", ImageFixtures.png()).andExpect(status().isNoContent());

		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(content().contentType("image/png"));
	}

	@Test
	void ignoresATraversingClientFileNameAndStoresUnderAGeneratedNameInsideTheRoot() throws Exception {
		for (String name : List.of("../../evil.png", "..\\..\\evil.png", "/etc/cron.d/evil.png", "C:\\evil.png")) {
			upload(aliceCar.getId(), adminAuth, name, "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		}

		assertThat(storedFiles()).hasSize(1).allSatisfy(file -> assertThat(file).matches("[0-9a-f-]{36}\\.png"));
		try (Stream<Path> walk = Files.walk(tempDir)) {
			assertThat(walk.filter(Files::isRegularFile).toList())
					.allSatisfy(file -> assertThat(file.getParent()).isEqualTo(uploads));
		}
	}

	@Test
	void replacesThePhotoAndRemovesTheOldFile() throws Exception {
		upload(aliceCar.getId(), adminAuth, "one.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		String oldFile = storedFiles().getFirst();

		upload(aliceCar.getId(), adminAuth, "two.jpg", "image/jpeg", ImageFixtures.jpeg()).andExpect(status().isNoContent());

		List<String> files = storedFiles();
		assertThat(files).hasSize(1).doesNotContain(oldFile);
		assertThat(files.getFirst()).endsWith(".jpg");
		assertThat(photoPathOf(aliceCar)).isEqualTo(files.getFirst());
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(content().contentType("image/jpeg"))
				.andExpect(content().bytes(ImageFixtures.jpeg()));
	}

	// access

	@Test
	void letsTheOwningCustomerDownloadAndRefusesEveryoneElse() throws Exception {
		byte[] png = ImageFixtures.png();
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", png).andExpect(status().isNoContent());

		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isOk())
				.andExpect(content().bytes(png));
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", bobAuth))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", mechanicAuth))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "access-denied"));
	}

	@Test
	void givesACustomerTheSameAnswerForAnotherCustomersPhotoAndForAnUnknownVehicle() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());

		String foreign = mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", bobAuth)
						.header("X-Request-Id", "same-request"))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString()
				.replace(String.valueOf(aliceCar.getId()), "ID");
		String unknown = mockMvc.perform(get("/api/vehicles/{id}/photo", 987654321L).header("Authorization", bobAuth)
						.header("X-Request-Id", "same-request"))
				.andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString()
				.replace("987654321", "ID");

		assertThat(foreign).isEqualTo(unknown);
	}

	@Test
	void doesNotLetACustomerOrAMechanicOrAnAnonymousCallerUpload() throws Exception {
		byte[] png = ImageFixtures.png();

		upload(aliceCar.getId(), aliceAuth, "car.png", "image/png", png).andExpect(status().isForbidden());
		upload(aliceCar.getId(), bobAuth, "car.png", "image/png", png).andExpect(status().isForbidden());
		upload(aliceCar.getId(), mechanicAuth, "car.png", "image/png", png).andExpect(status().isForbidden());
		upload(aliceCar.getId(), null, "car.png", "image/png", png).andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		assertThat(storedFiles()).isEmpty();
		assertThat(photoPathOf(aliceCar)).isNull();
	}

	@Test
	void answers401WithoutATokenOnDownload() throws Exception {
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "unauthenticated"));
	}

	@Test
	void takesThePhotoAwayFromTheFormerOwnerAfterATransferAndGivesItToTheNewOne() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			Vehicle car = vehicles.findById(aliceCar.getId()).orElseThrow();
			car.setCustomer(customers.findById(bob.getId()).orElseThrow());
		});

		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", bobAuth))
				.andExpect(status().isOk())
				.andExpect(content().bytes(ImageFixtures.png()));
	}

	// missing things

	@Test
	void answers404WhenTheVehicleHasNoPhotoForTheAdminAndForTheOwner() throws Exception {
		for (String auth : List.of(adminAuth, aliceAuth)) {
			mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", auth))
					.andExpect(status().isNotFound())
					.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
		}
	}

	@Test
	void answers404WhenThePhotoFileHasVanishedFromTheStorage() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		emptyDirectory(uploads);

		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "not-found"));
	}

	@Test
	void answers404ForAnUnknownVehicleToAnAdminOnBothEndpoints() throws Exception {
		mockMvc.perform(get("/api/vehicles/{id}/photo", 987654321L).header("Authorization", adminAuth))
				.andExpect(status().isNotFound());
		upload(987654321L, adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNotFound());

		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void refusesToReplaceThePhotoOfADeletedVehicleButStillLetsAnAdminReadIt() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		new TransactionTemplate(transactionManager).executeWithoutResult(
				status -> vehicles.findById(aliceCar.getId()).orElseThrow().markDeleted(TestData.NOW));

		upload(aliceCar.getId(), adminAuth, "car.jpg", "image/jpeg", ImageFixtures.jpeg())
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "data-conflict"));
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(status().isOk())
				.andExpect(content().bytes(ImageFixtures.png()));
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", aliceAuth))
				.andExpect(status().isForbidden());

		assertThat(storedFiles()).hasSize(1);
	}

	// invalid uploads

	@Test
	void rejectsTextNamedLikeAJpegAsAProblemAndKeepsTheCurrentPhoto() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		List<String> before = storedFiles();

		upload(aliceCar.getId(), adminAuth, "photo.jpg", "image/jpeg", "just some text".getBytes(StandardCharsets.UTF_8))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"))
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.errors[0].field").value("file"))
				.andExpect(jsonPath("$.errors[0].message").isNotEmpty());

		assertThat(storedFiles()).isEqualTo(before);
		mockMvc.perform(get("/api/vehicles/{id}/photo", aliceCar.getId()).header("Authorization", adminAuth))
				.andExpect(content().bytes(ImageFixtures.png()));
	}

	@Test
	void rejectsHtmlThatClaimsToBeAnImage() throws Exception {
		upload(aliceCar.getId(), adminAuth, "x.png", "image/png",
				"<html><script>alert(document.cookie)</script></html>".getBytes(StandardCharsets.UTF_8))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "validation-error"));

		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void rejectsAnEmptyFile() throws Exception {
		upload(aliceCar.getId(), adminAuth, "empty.png", "image/png", new byte[0])
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("file"));

		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void rejectsARequestWithoutTheFilePart() throws Exception {
		mockMvc.perform(MockMvcRequestBuilders.multipart(HttpMethod.PUT, "/api/vehicles/{id}/photo", aliceCar.getId())
						.header("Authorization", adminAuth))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void rejectsAFilePastTheSizeLimitWith413AndStoresNothing() throws Exception {
		byte[] justOver = ImageFixtures.pngOfSize(2 * 1024 + 1);

		upload(aliceCar.getId(), adminAuth, "big.png", "image/png", justOver)
				.andExpect(status().isPayloadTooLarge())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.type").value(URN_PREFIX + "payload-too-large"))
				.andExpect(jsonPath("$.status").value(413));

		assertThat(storedFiles()).isEmpty();
		assertThat(photoPathOf(aliceCar)).isNull();
		upload(aliceCar.getId(), adminAuth, "ok.png", "image/png", ImageFixtures.pngOfSize(2 * 1024))
				.andExpect(status().isNoContent());
	}

	@Test
	void doesNotAcceptAPhotoSentAsJson() throws Exception {
		mockMvc.perform(MockMvcRequestBuilders.put("/api/vehicles/{id}/photo", aliceCar.getId())
						.header("Authorization", adminAuth).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
	}

	// failure between the file write and the database update

	@Test
	void removesTheNewFileAndKeepsTheOldPhotoWhenTheTransactionFailsAfterTheFileWasWritten() throws Exception {
		upload(aliceCar.getId(), adminAuth, "car.png", "image/png", ImageFixtures.png()).andExpect(status().isNoContent());
		String oldFile = storedFiles().getFirst();
		SecurityContextHolder.getContext().setAuthentication(adminAuthentication());

		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			photoService.replace(aliceCar.getId(), new ByteArrayInputStream(ImageFixtures.jpeg()));
			assertThat(storedFiles()).as("the new file exists before the outcome is known").hasSize(2);
			throw new IllegalStateException("simulated failure before the commit");
		})).isInstanceOf(IllegalStateException.class);

		assertThat(storedFiles()).containsExactly(oldFile);
		assertThat(photoPathOf(aliceCar)).isEqualTo(oldFile);
	}

	// helpers

	private ResultActions upload(Long vehicleId, String authorization, String fileName, String declaredType, byte[] bytes)
			throws Exception {
		MockMultipartHttpServletRequestBuilder request = MockMvcRequestBuilders
				.multipart(HttpMethod.PUT, "/api/vehicles/{id}/photo", vehicleId)
				.file(new MockMultipartFile("file", fileName, declaredType, bytes));
		if (authorization != null) {
			request.header("Authorization", authorization);
		}
		return mockMvc.perform(request);
	}

	private String bearer(String username, Role role, Long employeeId, Long customerId) {
		AccountUserDetails account = new AccountUserDetails(username, "not-a-real-hash", 9000L, role, employeeId,
				customerId, true);
		return "Bearer " + jwtService.issue(account).accessToken();
	}

	private JwtAuthenticationToken adminAuthentication() {
		return new JwtAuthenticationToken(jwtService.parse(adminAuth.substring("Bearer ".length())),
				List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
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

	private String photoPathOf(Vehicle vehicle) {
		return jdbc.queryForObject("select photo_path from vehicle where id = ?", String.class, vehicle.getId());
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
