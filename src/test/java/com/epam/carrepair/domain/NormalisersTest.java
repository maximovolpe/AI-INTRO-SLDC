package com.epam.carrepair.domain;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class NormalisersTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
			"+34 600 111 222|+34600111222",
			"+34-600-111-222|+34600111222",
			"(600) 111-222|600111222",
			"  +1 (555) 010-9999  |+15550109999",
			"600111222|600111222",
			"+34 600 111 222|+34600111222",
			"\t600\t111\t|600111"
	})
	void removesSeparatorsFromPhoneAndKeepsTheLeadingPlus(String raw, String expected) {
		assertThat(Normalisers.phone(raw)).isEqualTo(expected);
	}

	@Test
	void leavesCharactersThatAreNotSeparatorsUntouchedSoValidationCanRejectThem() {
		assertThat(Normalisers.phone("+34 6OO abc")).isEqualTo("+346OOabc");
	}

	@Test
	void phoneNormalisationIsIdempotent() {
		String once = Normalisers.phone(" +34 (600) 111-222 ");

		assertThat(Normalisers.phone(once)).isEqualTo(once);
	}

	@Test
	void phoneOfBlankInputIsEmpty() {
		assertThat(Normalisers.phone("  - ( ) ")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
			"jtdkn3du0a0000001|JTDKN3DU0A0000001",
			"  jtdkn3du0a0000001  |JTDKN3DU0A0000001",
			"JTDKN3DU0A0000001|JTDKN3DU0A0000001",
			"1hGcm82633a004352|1HGCM82633A004352"
	})
	void upperCasesAndTrimsTheVin(String raw, String expected) {
		assertThat(Normalisers.vin(raw)).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
			"abc-1234|ABC-1234",
			"  ab 12 cd |AB 12 CD",
			"XYZ789|XYZ789"
	})
	void upperCasesAndTrimsTheLicensePlate(String raw, String expected) {
		assertThat(Normalisers.licensePlate(raw)).isEqualTo(expected);
	}

	@Test
	void upperCasingIsLocaleIndependent() {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("tr-TR"));

			assertThat(Normalisers.vin("iii")).isEqualTo("III");
			assertThat(Normalisers.licensePlate("iii")).isEqualTo("III");
		}
		finally {
			Locale.setDefault(previous);
		}
	}

	@ParameterizedTest
	@NullSource
	void keepsNullAsNull(String raw) {
		assertThat(Normalisers.phone(raw)).isNull();
		assertThat(Normalisers.vin(raw)).isNull();
		assertThat(Normalisers.licensePlate(raw)).isNull();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, value = {
			"oil-change|OIL-CHANGE",
			"  flt-0001 |FLT-0001",
			"A.b_c/d|A.B_C/D",
			"ALREADY-1|ALREADY-1"
	})
	void upperCasesAndTrimsCatalogCodes(String raw, String expected) {
		assertThat(Normalisers.catalogCode(raw)).isEqualTo(expected);
	}

	@Test
	void catalogCodeKeepsNullAsNullAndUsesTheRootLocale() {
		Locale previous = Locale.getDefault();
		Locale.setDefault(Locale.forLanguageTag("tr-TR"));
		try {
			assertThat(Normalisers.catalogCode(null)).isNull();
			assertThat(Normalisers.catalogCode("iii-1")).isEqualTo("III-1");
		}
		finally {
			Locale.setDefault(previous);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   " })
	void vinAndPlateOfBlankInputAreEmpty(String raw) {
		assertThat(Normalisers.vin(raw)).isEmpty();
		assertThat(Normalisers.licensePlate(raw)).isEmpty();
	}

}
