package com.epam.carrepair.security;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stateless bearer-token chain. Public: the login and the health endpoints (plus the API docs in dev and test).
 * Everything else needs a valid access token; per-endpoint roles are declared with {@code @PreAuthorize} on the
 * controllers.
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

	private static final String LOGIN_PATH = "/api/auth/login";

	/**
	 * The API description and Swagger UI are public only where developers and tests work; elsewhere they need a token
	 * like every other path. {@code /swagger-ui.html} is only the redirect to the UI.
	 */
	private static final Profiles API_DOCS_PROFILES = Profiles.of("dev", "test");
	private static final String[] API_DOCS_PATHS = {"/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html",
			"/swagger-ui/**"};

	@Bean
	JwtService jwtService(JwtProperties properties, Clock clock) {
		return new JwtService(properties, clock);
	}

	@Bean
	JwtDecoder jwtDecoder(JwtService jwtService) {
		return jwtService.decoder();
	}

	@Bean
	ProblemAuthenticationEntryPoint problemAuthenticationEntryPoint(JsonMapper mapper) {
		return new ProblemAuthenticationEntryPoint(mapper);
	}

	@Bean
	ProblemAccessDeniedHandler problemAccessDeniedHandler(JsonMapper mapper) {
		return new ProblemAccessDeniedHandler(mapper);
	}

	/**
	 * Turns the {@code role} claim into the authority {@code ROLE_<role>}, which {@code hasRole(...)} expects.
	 */
	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
		authorities.setAuthoritiesClaimName(JwtService.CLAIM_ROLE);
		authorities.setAuthorityPrefix(AccountUserDetails.ROLE_PREFIX);
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(authorities);
		return converter;
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
			JwtAuthenticationConverter jwtAuthenticationConverter, ProblemAuthenticationEntryPoint entryPoint,
			ProblemAccessDeniedHandler accessDeniedHandler, Environment environment) {
		boolean publicApiDocs = environment.acceptsProfiles(API_DOCS_PROFILES);
		return http
				// CSRF protection guards cookie-based sessions; this API is stateless and only accepts an
				// Authorization header, which a browser never attaches on its own, so there is nothing to forge.
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(requests -> {
					requests.requestMatchers(HttpMethod.POST, LOGIN_PATH).permitAll();
					requests.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
					if (publicApiDocs) {
						requests.requestMatchers(API_DOCS_PATHS).permitAll();
					}
					requests.requestMatchers("/actuator/**").hasRole("ADMIN");
					requests.anyRequest().authenticated();
				})
				.oauth2ResourceServer(resourceServer -> resourceServer
						.bearerTokenResolver(bearerTokenResolver())
						.jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(jwtAuthenticationConverter))
						.authenticationEntryPoint(entryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.exceptionHandling(handling -> handling
						.authenticationEntryPoint(entryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.build();
	}

	/**
	 * A stale token in the browser must not stop the user from logging in, so the login request ignores it.
	 */
	private static BearerTokenResolver bearerTokenResolver() {
		DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
		RequestMatcher login = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN_PATH);
		return request -> login.matches(request) ? null : resolver.resolve(request);
	}

}
