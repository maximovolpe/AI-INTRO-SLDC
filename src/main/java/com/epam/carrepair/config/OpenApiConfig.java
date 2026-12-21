package com.epam.carrepair.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Describes the API and its bearer-token scheme. Every operation requires the scheme unless it opts out with an
 * empty {@code @SecurityRequirements} (the login does).
 */
@Configuration
public class OpenApiConfig {

	public static final String BEARER_AUTH = "bearerAuth";

	@Bean
	OpenAPI carRepairOpenApi() {
		return new OpenAPI()
				.info(new Info()
						.title("Car Repair Station API")
						.version("v1")
						.description("Customers, vehicles, work orders with an enforced lifecycle, services, parts, "
								+ "payments and an audit log. Obtain a token with POST /api/auth/login and send it as "
								+ "'Authorization: Bearer <token>'. Errors are RFC 7807 application/problem+json."))
				.components(new Components()
						.addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
								.type(SecurityScheme.Type.HTTP)
								.scheme("bearer")
								.bearerFormat("JWT")
								.description("Access token returned by POST /api/auth/login")))
				.addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
	}

}
