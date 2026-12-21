package com.epam.carrepair.security;

import java.time.Instant;
import java.util.List;

import com.epam.carrepair.domain.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityContextCurrentActorTest {

	private final SecurityContextCurrentActor actor = new SecurityContextCurrentActor();

	@AfterEach
	void clearTheContext() {
		SecurityContextHolder.clearContext();
	}

	@Test
	void readsAStaffCallerFromTheTokenClaims() {
		authenticate(Jwt.withTokenValue("t").header("alg", "HS256").subject("mario")
				.claim("role", "MECHANIC").claim("accountId", 7L).claim("employeeId", 3L)
				.issuedAt(Instant.parse("2026-12-17T09:00:00Z")).build(), "ROLE_MECHANIC");

		assertThat(actor.username()).isEqualTo("mario");
		assertThat(actor.role()).isEqualTo(Role.MECHANIC);
		assertThat(actor.accountId()).isEqualTo(7L);
		assertThat(actor.employeeId()).isEqualTo(3L);
		assertThat(actor.customerId()).isNull();
	}

	@Test
	void readsACustomerCallerFromTheTokenClaims() {
		authenticate(Jwt.withTokenValue("t").header("alg", "HS256").subject("alice")
				.claim("role", "CUSTOMER").claim("accountId", 9).claim("customerId", 41L).build(), "ROLE_CUSTOMER");

		assertThat(actor.role()).isEqualTo(Role.CUSTOMER);
		assertThat(actor.accountId()).isEqualTo(9L);
		assertThat(actor.customerId()).isEqualTo(41L);
		assertThat(actor.employeeId()).isNull();
	}

	@Test
	void failsWhenNobodyIsAuthenticated() {
		assertThatThrownBy(actor::username).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
		assertThatThrownBy(actor::role).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
	}

	@Test
	void failsWhenTheCallerDidNotAuthenticateWithAToken() {
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("bob", "x",
				List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));

		assertThatThrownBy(actor::accountId).isInstanceOf(AuthenticationCredentialsNotFoundException.class);
	}

	private static void authenticate(Jwt jwt, String authority) {
		SecurityContextHolder.getContext()
				.setAuthentication(new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority(authority))));
	}

}
