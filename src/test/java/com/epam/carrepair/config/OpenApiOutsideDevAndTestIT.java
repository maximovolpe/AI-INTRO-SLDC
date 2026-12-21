package com.epam.carrepair.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Replaces the {@code test} profile with a production-like one. The test settings (H2, signing key) are loaded as a
 * property file, so the context starts, but neither {@code dev} nor {@code test} is active.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("production-like")
@TestPropertySource(locations = "classpath:application-test.properties")
class OpenApiOutsideDevAndTestIT {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void requiresATokenForTheApiDescription() throws Exception {
		mockMvc.perform(get("/v3/api-docs"))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"));
	}

	@Test
	void requiresATokenForTheSwaggerUi() throws Exception {
		mockMvc.perform(get("/swagger-ui/index.html"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void keepsTheHealthEndpointPublic() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk());
	}

}
