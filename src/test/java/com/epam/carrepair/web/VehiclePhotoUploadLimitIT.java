package com.epam.carrepair.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.security.AccountUserDetails;
import com.epam.carrepair.security.JwtService;
import com.epam.carrepair.support.ImageFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The servlet container's multipart limit ({@code spring.servlet.multipart.max-file-size}) is only enforced by a real
 * server, not by MockMvc, so this class starts one on a random port. It needs no database rows: the oversize request
 * is refused while the body is parsed, before any vehicle is looked up, and the token is valid from its claims alone.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class VehiclePhotoUploadLimitIT {

	private static final String BOUNDARY = "----photo-limit-boundary";
	private static final long UNKNOWN_VEHICLE = 987_654_321L;

	@TempDir
	static Path tempDir;

	@DynamicPropertySource
	static void storageRoot(DynamicPropertyRegistry registry) {
		registry.add("app.storage.root", () -> tempDir.resolve("uploads").toString());
	}

	@LocalServerPort
	private int port;
	@Autowired
	private JwtService jwtService;
	@Autowired
	private JsonMapper json;

	@Test
	void refusesAFileOverTheMultipartLimitWith413AsAProblemAndStoresNothing() throws Exception {
		byte[] overTheLimit = ImageFixtures.pngOfSize(5 * 1024 * 1024 + 1024);

		HttpResponse<String> response = put(overTheLimit);

		assertThat(response.statusCode()).isEqualTo(413);
		assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
		JsonNode body = json.readTree(response.body());
		assertThat(body.get("type").asString()).isEqualTo("urn:car-repair:problem:payload-too-large");
		assertThat(body.get("status").asInt()).isEqualTo(413);
		assertThat(body.get("detail").asString()).doesNotContain("Tomcat", "FileUpload", "java.");
		assertThat(filesUnder(tempDir)).isEmpty();
	}

	@Test
	void letsAFileWithinTheLimitThroughToTheController() throws Exception {
		HttpResponse<String> response = put(ImageFixtures.png());

		// 404: the multipart parser accepted the file and the controller found no such vehicle.
		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(filesUnder(tempDir)).isEmpty();
	}

	private HttpResponse<String> put(byte[] file) throws Exception {
		String token = jwtService
				.issue(new AccountUserDetails("limit-admin", "not-a-real-hash", 9000L, Role.ADMIN, 9001L, null, true))
				.accessToken();
		HttpRequest request = HttpRequest
				.newBuilder(URI.create("http://localhost:" + port + "/api/vehicles/" + UNKNOWN_VEHICLE + "/photo"))
				.header("Authorization", "Bearer " + token)
				.header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
				.PUT(BodyPublishers.ofByteArray(multipart(file)))
				.build();
		try (HttpClient client = HttpClient.newHttpClient()) {
			return client.send(request, BodyHandlers.ofString());
		}
	}

	private static byte[] multipart(byte[] file) {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.writeBytes(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"big.png\"\r\n"
				+ "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
		body.writeBytes(file);
		body.writeBytes(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
		return body.toByteArray();
	}

	private static List<Path> filesUnder(Path directory) throws IOException {
		try (Stream<Path> walk = Files.walk(directory)) {
			return walk.filter(Files::isRegularFile).toList();
		}
	}

}
