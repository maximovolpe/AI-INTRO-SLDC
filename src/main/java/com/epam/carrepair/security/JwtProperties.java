package com.epam.carrepair.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Token settings under {@code app.jwt}. The secret has no default outside the dev and test profiles; an absent or
 * short secret fails the binding, and with it the application start. The secret is never part of {@link #toString()}.
 *
 * @param secret HMAC-SHA256 signing key, at least {@value #MIN_SECRET_BYTES} bytes (UTF-8)
 * @param ttl    lifetime of an access token
 */
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, @DefaultValue("60m") Duration ttl) {

	public static final int MIN_SECRET_BYTES = 32;

	public JwtProperties {
		if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
			throw new IllegalArgumentException(
					"app.jwt.secret must be set and at least " + MIN_SECRET_BYTES + " bytes long (set JWT_SECRET)");
		}
		if (ttl == null || ttl.isZero() || ttl.isNegative()) {
			throw new IllegalArgumentException("app.jwt.ttl must be a positive duration");
		}
	}

	@Override
	public String toString() {
		return "JwtProperties[secret=<redacted>, ttl=" + ttl + "]";
	}

}
