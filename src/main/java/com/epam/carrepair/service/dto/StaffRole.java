package com.epam.carrepair.service.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.epam.carrepair.domain.Role;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

/**
 * An employee is an ADMIN or a MECHANIC; CUSTOMER is a valid {@link Role} but never an employee role. A
 * {@code null} value is left to {@code @NotNull}.
 */
@Documented
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = StaffRole.Validator.class)
public @interface StaffRole {

	String message() default "must be ADMIN or MECHANIC";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

	class Validator implements ConstraintValidator<StaffRole, Role> {

		@Override
		public boolean isValid(Role value, ConstraintValidatorContext context) {
			return value == null || value == Role.ADMIN || value == Role.MECHANIC;
		}

	}

}
