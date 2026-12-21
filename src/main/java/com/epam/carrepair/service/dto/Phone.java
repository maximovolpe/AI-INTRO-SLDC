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
 * A phone number that is well-formed once {@link Normalisers#phone(String)} has removed spaces, dashes and
 * parentheses: an optional leading {@code +} and 7 to 15 digits (the E.164 maximum). {@code null} and blank values
 * are left to {@code @NotBlank}, so a missing phone produces one message, not two.
 */
@Documented
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = Phone.Validator.class)
public @interface Phone {

	String message() default "must be a phone number of 7 to 15 digits, optionally starting with +";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	class Validator implements ConstraintValidator<Phone, CharSequence> {

		private static final Pattern WELL_FORMED = Pattern.compile("\\+?[0-9]{7,15}");

		@Override
		public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
			if (value == null || value.toString().isBlank()) {
				return true;
			}
			return WELL_FORMED.matcher(Normalisers.phone(value.toString())).matches();
		}

	}

}
