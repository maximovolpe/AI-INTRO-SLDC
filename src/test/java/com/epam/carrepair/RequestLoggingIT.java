package com.epam.carrepair;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest(properties = "logging.structured.format.console=ecs")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingIT {

	private static final String HEADER = "X-Request-Id";

	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	@Autowired
	private MockMvc mockMvc;

	@Test
	void writesParseableStructuredLogLineContainingTheRequestId(CapturedOutput output) throws Exception {
		String requestId = mockMvc.perform(get("/actuator/health").header(HEADER, "client-id-42"))
				.andReturn().getResponse().getHeader(HEADER);

		List<Map<String, Object>> entries = structuredEntriesFor(output, requestId);

		assertThat(entries).isNotEmpty();
		assertThat(entries.get(0)).containsEntry("requestId", "client-id-42");
		assertThat(entries.get(0).get("message").toString()).contains("GET /actuator/health");
	}

	@Test
	void generatesRequestIdWhenClientSendsNone() throws Exception {
		String requestId = mockMvc.perform(get("/actuator/health")).andReturn().getResponse().getHeader(HEADER);

		assertThat(requestId).matches("[A-Za-z0-9-]{1,64}");
	}

	@Test
	void echoesClientRequestIdThatMatchesTheAcceptedPattern() throws Exception {
		String accepted = "A".repeat(64);

		String requestId = mockMvc.perform(get("/actuator/health").header(HEADER, accepted))
				.andReturn().getResponse().getHeader(HEADER);

		assertThat(requestId).isEqualTo(accepted);
	}

	@Test
	void replacesClientRequestIdThatDoesNotMatchTheAcceptedPattern() throws Exception {
		List<String> rejected = List.of("has space", "semi;colon", "A".repeat(65), "under_score");

		for (String candidate : rejected) {
			String requestId = mockMvc.perform(get("/actuator/health").header(HEADER, candidate))
					.andReturn().getResponse().getHeader(HEADER);

			assertThat(requestId).isNotEqualTo(candidate).matches("[A-Za-z0-9-]{1,64}");
		}
	}

	private List<Map<String, Object>> structuredEntriesFor(CapturedOutput output, String requestId) {
		return output.getAll().lines()
				.filter(line -> line.startsWith("{"))
				.map(line -> jsonMapper.readValue(line, new TypeReference<Map<String, Object>>() { }))
				.filter(entry -> requestId.equals(entry.get("requestId")))
				.toList();
	}

}
