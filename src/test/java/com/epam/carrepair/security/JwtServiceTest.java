package com.epam.carrepair.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import javax.crypto.spec.SecretKeySpec;

import com.epam.carrepair.domain.Role;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

	private static final String SECRET = "unit-test-signing-key-0123456789abcdef-padding";
	private static final String OTHER_SECRET = "another-unit-test-key-0123456789abcdef-padding";
	private static final Instant NOW = Instant.parse("2026-12-17T09:00:00Z");
	private static final Duration TTL = Duration.ofMinutes(60);

	private final JwtService service = serviceAt(SECRET, NOW);

	@Test
	void roundTripsTheClaimsOfAStaffAccount() {
		AccountUserDetails mechanic = new AccountUserDetails("mario", "hash", 7L, Role.MECHANIC, 3L, null, true);

		JwtService.IssuedToken token = service.issue(mechanic);
		Jwt jwt = service.parse(token.accessToken());

		assertThat(jwt.getSubject()).isEqualTo("mario");
		assertThat(jwt.getClaimAsString(JwtService.CLAIM_ROLE)).isEqualTo("MECHANIC");
		assertThat(((Number) jwt.getClaim(JwtService.CLAIM_ACCOUNT_ID)).longValue()).isEqualTo(7L);
		assertThat(((Number) jwt.getClaim(JwtService.CLAIM_EMPLOYEE_ID)).longValue()).isEqualTo(3L);
		assertThat(jwt.hasClaim(JwtService.CLAIM_CUSTOMER_ID)).isFalse();
		assertThat(jwt.getIssuedAt()).isEqualTo(NOW);
		assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(TTL));
	}

	@Test
	void roundTripsTheClaimsOfACustomerAccount() {
		AccountUserDetails customer = new AccountUserDetails("alice", "hash", 9L, Role.CUSTOMER, null, 41L, true);

		Jwt jwt = service.parse(service.issue(customer).accessToken());

		assertThat(jwt.getClaimAsString(JwtService.CLAIM_ROLE)).isEqualTo("CUSTOMER");
		assertThat(((Number) jwt.getClaim(JwtService.CLAIM_CUSTOMER_ID)).longValue()).isEqualTo(41L);
		assertThat(jwt.hasClaim(JwtService.CLAIM_EMPLOYEE_ID)).isFalse();
	}

	@Test
	void describesTheTokenForTheLoginResponse() {
		JwtService.IssuedToken token = service.issue(admin());

		assertThat(token.tokenType()).isEqualTo("Bearer");
		assertThat(token.expiresIn()).isEqualTo(3600L);
		assertThat(token.username()).isEqualTo("boss");
		assertThat(token.role()).isEqualTo(Role.ADMIN);
	}

	@Test
	void usesTheConfiguredLifetime() {
		JwtService shortLived = new JwtService(new JwtProperties(SECRET, Duration.ofSeconds(90)),
				Clock.fixed(NOW, ZoneOffset.UTC));

		JwtService.IssuedToken token = shortLived.issue(admin());

		assertThat(token.expiresIn()).isEqualTo(90L);
		assertThat(shortLived.parse(token.accessToken()).getExpiresAt()).isEqualTo(NOW.plusSeconds(90));
	}

	@Test
	void acceptsATokenJustBeforeItExpires() {
		String token = service.issue(admin()).accessToken();

		assertThat(serviceAt(SECRET, NOW.plus(TTL).minusSeconds(1)).parse(token).getSubject()).isEqualTo("boss");
	}

	@Test
	void rejectsAnExpiredToken() {
		String token = service.issue(admin()).accessToken();

		assertThatThrownBy(() -> serviceAt(SECRET, NOW.plus(TTL).plusSeconds(1)).parse(token))
				.isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsATokenWhosePayloadWasChanged() {
		String[] parts = service.issue(mechanicAccount()).accessToken().split("\\.");
		String forgedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(("{\"sub\":\"mario\","
				+ "\"role\":\"ADMIN\",\"accountId\":7,\"exp\":" + NOW.plus(TTL).getEpochSecond() + "}")
				.getBytes(StandardCharsets.UTF_8));
		String tampered = parts[0] + "." + forgedPayload + "." + parts[2];

		assertThatThrownBy(() -> service.parse(tampered)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsATokenSignedWithAnotherSecret() {
		String token = serviceAt(OTHER_SECRET, NOW).issue(admin()).accessToken();

		assertThatThrownBy(() -> service.parse(token)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsAnUnsignedToken() {
		String unsigned = new PlainJWT(new JWTClaimsSet.Builder()
				.subject("boss")
				.claim(JwtService.CLAIM_ROLE, "ADMIN")
				.claim(JwtService.CLAIM_ACCOUNT_ID, 1)
				.expirationTime(Date.from(NOW.plus(TTL)))
				.build()).serialize();

		assertThatThrownBy(() -> service.parse(unsigned)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsMalformedTokens() {
		assertThatThrownBy(() -> service.parse("not-a-token")).isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> service.parse("a.b.c")).isInstanceOf(JwtException.class);
		assertThatThrownBy(() -> service.parse("")).isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsASignedTokenWithoutARole() {
		String token = signedToken(JwtClaimsSet.builder().subject("boss").issuedAt(NOW).expiresAt(NOW.plus(TTL))
				.claim(JwtService.CLAIM_ACCOUNT_ID, 1L));

		assertThatThrownBy(() -> service.parse(token)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsASignedTokenWithAnUnknownRole() {
		String token = signedToken(JwtClaimsSet.builder().subject("boss").issuedAt(NOW).expiresAt(NOW.plus(TTL))
				.claim(JwtService.CLAIM_ROLE, "SUPERUSER").claim(JwtService.CLAIM_ACCOUNT_ID, 1L));

		assertThatThrownBy(() -> service.parse(token)).isInstanceOf(JwtException.class);
	}

	@Test
	void rejectsASignedTokenWithoutAnAccountId() {
		String token = signedToken(JwtClaimsSet.builder().subject("boss").issuedAt(NOW).expiresAt(NOW.plus(TTL))
				.claim(JwtService.CLAIM_ROLE, "ADMIN"));

		assertThatThrownBy(() -> service.parse(token)).isInstanceOf(JwtException.class);
	}

	@Test
	void sharesItsRulesWithTheDecoderOfTheFilterChain() {
		String token = serviceAt(OTHER_SECRET, NOW).issue(admin()).accessToken();

		assertThatThrownBy(() -> service.decoder().decode(token)).isInstanceOf(JwtException.class);
	}

	@Test
	void doesNotPrintTheTokenInItsStringForm() {
		JwtService.IssuedToken token = service.issue(admin());

		assertThat(token.toString()).doesNotContain(token.accessToken());
	}

	private static JwtService serviceAt(String secret, Instant now) {
		return new JwtService(new JwtProperties(secret, TTL), Clock.fixed(now, ZoneOffset.UTC));
	}

	private static AccountUserDetails admin() {
		return new AccountUserDetails("boss", "hash", 1L, Role.ADMIN, 2L, null, true);
	}

	private static AccountUserDetails mechanicAccount() {
		return new AccountUserDetails("mario", "hash", 7L, Role.MECHANIC, 3L, null, true);
	}

	/** Signs arbitrary claims with the right key, to prove the claim checks and not only the signature checks. */
	private static String signedToken(JwtClaimsSet.Builder claims) {
		NimbusJwtEncoder encoder = new NimbusJwtEncoder(
				new ImmutableSecret<>(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256")));
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
				.getTokenValue();
	}

}
