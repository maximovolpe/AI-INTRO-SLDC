package com.epam.carrepair.service.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

import com.epam.carrepair.domain.Normalisers;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * A VIN that is well-formed once {@link Normalisers#vin(String)} has trimmed and upper-cased it: exactly 17 characters
 * of {@code [A-HJ-NPR-Z0-9]} (the letters I, O and Q are never used in a VIN). {@code null} and blank values are left
 * to {@code @NotBlank}, so a missing VIN produces one message, not two.
 */
@Documented
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Vin.Validator.class)
public @interface Vin {

	String message() default "must be 17 characters: digits and letters except I, O and Q";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	class Validator implements ConstraintValidator<Vin, CharSequence> {

		private static final Pattern WELL_FORMED = Pattern.compile("[A-HJ-NPR-Z0-9]{17}");

		@Override
		public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
			if (value == null || value.toString().isBlank()) {
				return true;
			}
			return WELL_FORMED.matcher(Normalisers.vin(value.toString())).matches();
		}

	}

}
