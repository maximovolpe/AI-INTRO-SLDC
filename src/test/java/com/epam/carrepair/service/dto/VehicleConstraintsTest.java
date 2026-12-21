package com.epam.carrepair.service.dto;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import jakarta.validation.ConstraintValidatorContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The year bound moves with the injected clock; VIN and year rules are checked without any Spring context. */
class VehicleConstraintsTest {

	private static final Clock DECEMBER_2026 = Clock.fixed(Instant.parse("2026-12-17T09:30:00Z"), ZoneOffset.UTC);
	private static final Clock NEW_YEARS_EVE_2027 = Clock.fixed(Instant.parse("2027-12-31T23:59:59Z"), ZoneOffset.UTC);
	private static final Clock NEW_YEAR_2028 = Clock.fixed(Instant.parse("2028-01-01T00:00:00Z"), ZoneOffset.UTC);

	private final Vin.Validator vin = new Vin.Validator();

	// model year

	@ParameterizedTest(name = "model year {0} is accepted in December 2026")
	@ValueSource(ints = {1900, 1999, 2026, 2027})
	void acceptsYearsFromNineteenHundredToNextYear(int year) {
		ConstraintValidatorContext context = Mockito.mock(ConstraintValidatorContext.class);

		assertThat(new ModelYear.Validator(DECEMBER_2026).isValid(year, context)).isTrue();

		verifyNoInteractions(context);
	}

	@ParameterizedTest(name = "model year {0} is rejected in December 2026")
	@ValueSource(ints = {1899, 0, -2026, 2028, 3000})
	void rejectsYearsBeforeNineteenHundredAndAfterNextYear(int year) {
		ConstraintValidatorContext context = contextThatBuildsViolations();

		assertThat(new ModelYear.Validator(DECEMBER_2026).isValid(year, context)).isFalse();

		verify(context).buildConstraintViolationWithTemplate("must be between 1900 and 2027");
	}

	@Test
	void treatsAMissingYearAsValidBecauseTheYearIsOptional() {
		assertThat(new ModelYear.Validator(DECEMBER_2026).isValid(null, null)).isTrue();
	}

	@Test
	void movesTheUpperBoundWithTheClockAtTheTurnOfTheYear() {
		ConstraintValidatorContext context = contextThatBuildsViolations();

		assertThat(new ModelYear.Validator(NEW_YEARS_EVE_2027).isValid(2028, context)).isTrue();
		assertThat(new ModelYear.Validator(NEW_YEARS_EVE_2027).isValid(2029, context)).isFalse();
		assertThat(new ModelYear.Validator(NEW_YEAR_2028).isValid(2029, context)).isTrue();
		assertThat(new ModelYear.Validator(NEW_YEAR_2028).isValid(2030, context)).isFalse();
	}

	// vin

	@ParameterizedTest(name = "VIN \"{0}\" is accepted")
	@ValueSource(strings = {"JTDKN3DU0A0000001", "jtdkn3du0a0000001", "  WVWZZZ1JZ3W386752  ", "11111111111111111"})
	void acceptsSeventeenValidCharactersInAnyCaseAroundWhitespace(String value) {
		assertThat(vin.isValid(value, null)).isTrue();
	}

	@ParameterizedTest(name = "VIN \"{0}\" is rejected")
	@ValueSource(strings = {"JTDKN3DU0A000000", "JTDKN3DU0A00000011", "JTDKN3DU0A000000I", "JTDKN3DU0A000000O",
			"JTDKN3DU0A000000Q", "JTDKN3DU0A0000-01", "JTDKN3DU0A00000 1", "JTDKN3DU0A00000é1"})
	void rejectsWrongLengthLettersIOQAndOtherCharacters(String value) {
		assertThat(vin.isValid(value, null)).isFalse();
	}

	@Test
	void leavesNullAndBlankToNotBlank() {
		assertThat(vin.isValid(null, null)).isTrue();
		assertThat(vin.isValid("   ", null)).isTrue();
	}

	private static ConstraintValidatorContext contextThatBuildsViolations() {
		ConstraintValidatorContext context = Mockito.mock(ConstraintValidatorContext.class);
		ConstraintValidatorContext.ConstraintViolationBuilder builder = Mockito
				.mock(ConstraintValidatorContext.ConstraintViolationBuilder.class);
		when(context.buildConstraintViolationWithTemplate(anyString())).thenReturn(builder);
		return context;
	}

}
