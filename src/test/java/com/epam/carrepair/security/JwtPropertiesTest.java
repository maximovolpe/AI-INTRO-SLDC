package com.epam.carrepair.security;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The binder is what Spring Boot uses at startup, so a failing bind here is a failing application start.
 */
class JwtPropertiesTest {

	private static final String LONG_ENOUGH = "0123456789abcdef0123456789abcdef";

	@Test
	void acceptsASecretOfExactlyThirtyTwoBytes() {
		JwtProperties properties = bind(Map.of("app.jwt.secret", LONG_ENOUGH));

		assertThat(properties.secret()).isEqualTo(LONG_ENOUGH);
		assertThat(properties.ttl()).isEqualTo(Duration.ofMinutes(60));
	}

	@Test
	void readsTheConfiguredLifetime() {
		JwtProperties properties = bind(Map.of("app.jwt.secret", LONG_ENOUGH, "app.jwt.ttl", "15m"));

		assertThat(properties.ttl()).isEqualTo(Duration.ofMinutes(15));
	}

	@Test
	void failsTheBindingForASecretOfThirtyOneBytes() {
		Map<String, Object> source = Map.of("app.jwt.secret", LONG_ENOUGH.substring(1));

		assertThatThrownBy(() -> bind(source)).isInstanceOf(BindException.class);
	}

	@Test
	void failsTheBindingForAnEmptySecretSuchAsAnUnsetEnvironmentVariable() {
		Map<String, Object> source = Map.of("app.jwt.secret", "");

		assertThatThrownBy(() -> bind(source)).isInstanceOf(BindException.class);
	}

	@Test
	void failsTheBindingWhenTheSecretIsMissing() {
		Map<String, Object> source = Map.of("app.jwt.ttl", "60m");

		assertThatThrownBy(() -> bind(source)).isInstanceOf(BindException.class);
	}

	@Test
	void countsBytesNotCharacters() {
		String sixteenTwoByteCharacters = "é".repeat(16);

		assertThat(new JwtProperties(sixteenTwoByteCharacters, Duration.ofMinutes(1)).secret())
				.hasSize(16);
		assertThatThrownBy(() -> new JwtProperties("é".repeat(15), Duration.ofMinutes(1)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsANonPositiveLifetime() {
		assertThatThrownBy(() -> new JwtProperties(LONG_ENOUGH, Duration.ZERO))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new JwtProperties(LONG_ENOUGH, Duration.ofMinutes(-1)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void neverPrintsTheSecret() {
		assertThat(new JwtProperties(LONG_ENOUGH, Duration.ofMinutes(1)).toString()).doesNotContain(LONG_ENOUGH);
	}

	private static JwtProperties bind(Map<String, Object> properties) {
		return new Binder(new MapConfigurationPropertySource(properties))
				.bindOrCreate("app.jwt", JwtProperties.class);
	}

}
