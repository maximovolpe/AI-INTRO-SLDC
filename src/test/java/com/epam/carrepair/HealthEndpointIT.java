package com.epam.carrepair;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class HealthEndpointIT {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void reportsUpWithoutCredentials() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk())
				.andExpect(content().json("{\"status\":\"UP\"}", true));
	}

	@Test
	void doesNotExposeEnvironmentEndpoint() throws Exception {
		int status = mockMvc.perform(get("/actuator/env")).andReturn().getResponse().getStatus();

		assertThat(status).isIn(401, 404);
	}

	@Test
	void requiresAuthenticationForOtherPaths() throws Exception {
		mockMvc.perform(get("/api/anything"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void healthBodyContainsOnlyTheStatus() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(jsonPath("$.status").value("UP"))
				.andExpect(jsonPath("$.components").doesNotExist());
	}

}
