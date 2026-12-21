package com.epam.carrepair.service.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.time.Clock;
import java.time.Year;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * A model year from 1900 up to the year after the current one (next year's models are on
 * sale before the year starts). The current year comes from the injected {@link Clock}, so the bound moves with
 * time and tests can fix it. {@code null} is valid: the year is optional.
 *
 * <p>The validator takes the {@code Clock} through its constructor; Spring creates validators as beans, so the
 * constraint works wherever Spring's validator is used (the web layer, the full context) and not with a bare
 * {@code Validation.buildDefaultValidatorFactory()}.
 */
@Documented
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ModelYear.Validator.class)
public @interface ModelYear {

	String message() default "must be a valid model year";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	class Validator implements ConstraintValidator<ModelYear, Integer> {

		static final int OLDEST_YEAR = 1900;

		private final Clock clock;

		public Validator(Clock clock) {
			this.clock = clock;
		}

		@Override
		public boolean isValid(Integer value, ConstraintValidatorContext context) {
			if (value == null) {
				return true;
			}
			int newest = Year.now(clock).getValue() + 1;
			if (value >= OLDEST_YEAR && value <= newest) {
				return true;
			}
			// Both bounds are numbers computed here, so the template cannot contain user input.
			context.disableDefaultConstraintViolation();
			context.buildConstraintViolationWithTemplate("must be between " + OLDEST_YEAR + " and " + newest)
					.addConstraintViolation();
			return false;
		}

	}

}
