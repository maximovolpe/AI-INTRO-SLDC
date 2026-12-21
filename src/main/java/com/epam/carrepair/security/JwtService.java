package com.epam.carrepair.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.epam.carrepair.domain.Role;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Issues and verifies the HS256 access tokens. Claims: {@code sub} (username), {@code role}, {@code accountId} and,
 * when present, {@code employeeId} or {@code customerId}, plus {@code iat} and {@code exp}. Time comes from the
 * injected clock, so tokens can be tested without waiting.
 */
public class JwtService {

	public static final String CLAIM_ROLE = "role";
	public static final String CLAIM_ACCOUNT_ID = "accountId";
	public static final String CLAIM_EMPLOYEE_ID = "employeeId";
	public static final String CLAIM_CUSTOMER_ID = "customerId";
	public static final String TOKEN_TYPE = "Bearer";

	private final Clock clock;
	private final Duration ttl;
	private final JwtEncoder encoder;
	private final NimbusJwtDecoder decoder;

	public JwtService(JwtProperties properties, Clock clock) {
		this.clock = clock;
		this.ttl = properties.ttl();
		SecretKey key = new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
		this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
		timestamps.setClock(clock);
		OAuth2TokenValidator<Jwt> requiredClaims = JwtService::validateRequiredClaims;
		this.decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamps, requiredClaims));
	}

	/**
	 * The token and what a login response needs to describe it.
	 *
	 * @param expiresIn lifetime in seconds
	 */
	public record IssuedToken(String accessToken, String tokenType, long expiresIn, String username, Role role) {

		@Override
		public String toString() {
			return "IssuedToken[accessToken=<redacted>, tokenType=" + tokenType + ", expiresIn=" + expiresIn
					+ ", username=" + username + ", role=" + role + "]";
		}

	}

	public IssuedToken issue(AccountUserDetails account) {
		Instant issuedAt = clock.instant();
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
				.subject(account.getUsername())
				.issuedAt(issuedAt)
				.expiresAt(issuedAt.plus(ttl))
				.claim(CLAIM_ROLE, account.getRole().name())
				.claim(CLAIM_ACCOUNT_ID, account.getAccountId());
		if (account.getEmployeeId() != null) {
			claims.claim(CLAIM_EMPLOYEE_ID, account.getEmployeeId());
		}
		if (account.getCustomerId() != null) {
			claims.claim(CLAIM_CUSTOMER_ID, account.getCustomerId());
		}
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		String token = encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
		return new IssuedToken(token, TOKEN_TYPE, ttl.toSeconds(), account.getUsername(), account.getRole());
	}

	/**
	 * @throws JwtException when the token is malformed, unsigned, signed with another key, expired or lacks the claims
	 */
	public Jwt parse(String token) {
		return decoder.decode(token);
	}

	/** The decoder the resource-server filter uses, so the filter and {@link #parse} apply the same rules. */
	public JwtDecoder decoder() {
		return decoder;
	}

	private static OAuth2TokenValidatorResult validateRequiredClaims(Jwt jwt) {
		String subject = jwt.getSubject();
		if (subject == null || subject.isBlank()) {
			return invalid("The token has no subject");
		}
		if (!(jwt.getClaim(CLAIM_ACCOUNT_ID) instanceof Number)) {
			return invalid("The token has no account id");
		}
		if (!(jwt.getClaim(CLAIM_ROLE) instanceof String role) || !isRole(role)) {
			return invalid("The token has no valid role");
		}
		return OAuth2TokenValidatorResult.success();
	}

	private static boolean isRole(String value) {
		for (Role role : Role.values()) {
			if (role.name().equals(value)) {
				return true;
			}
		}
		return false;
	}

	private static OAuth2TokenValidatorResult invalid(String description) {
		return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
	}

}
