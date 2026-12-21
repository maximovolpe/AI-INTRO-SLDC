package com.epam.carrepair.web.error;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import com.epam.carrepair.domain.workorder.IllegalTransitionException;
import com.epam.carrepair.domain.workorder.MissingReasonException;
import com.epam.carrepair.domain.workorder.PreconditionFailedException;
import com.epam.carrepair.domain.workorder.TransitionForbiddenException;
import com.epam.carrepair.problem.ProblemDetails;
import com.epam.carrepair.problem.ProblemDetails.FieldViolation;
import com.epam.carrepair.problem.ProblemTypes;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.InvalidRequestException;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.storage.FileTooLargeException;
import com.epam.carrepair.service.storage.InvalidFileException;
import com.epam.carrepair.web.InvalidFilterException;
import com.epam.carrepair.web.InvalidPagingException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The single place that turns exceptions into {@code application/problem+json}. It only maps: no business logic and
 * no decisions beyond the status of each exception type. Problems that Spring MVC raises itself (unsupported method,
 * missing parameter, unknown path, ...) pass through {@link #handleExceptionInternal} so they share the same shape.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

	/** Name of the multipart part that carries an uploaded file. */
	private static final String UPLOAD_FIELD = "file";

	@ExceptionHandler(ResourceNotFoundException.class)
	ProblemDetail handleNotFound(ResourceNotFoundException ex, HttpServletRequest request) {
		return problem(HttpStatus.NOT_FOUND, ProblemTypes.NOT_FOUND, "Resource not found", ex.getMessage(), request);
	}

	@ExceptionHandler(ConflictException.class)
	ProblemDetail handleConflict(ConflictException ex, HttpServletRequest request) {
		return problem(HttpStatus.CONFLICT, ProblemTypes.DATA_CONFLICT, "Data conflict", ex.getMessage(), request);
	}

	@ExceptionHandler(IllegalTransitionException.class)
	ProblemDetail handleIllegalTransition(IllegalTransitionException ex, HttpServletRequest request) {
		return problem(HttpStatus.CONFLICT, ProblemTypes.ILLEGAL_TRANSITION, "Illegal status transition",
				ex.getMessage(), request);
	}

	@ExceptionHandler(PreconditionFailedException.class)
	ProblemDetail handlePreconditionFailed(PreconditionFailedException ex, HttpServletRequest request) {
		return problem(HttpStatus.CONFLICT, ProblemTypes.PRECONDITION_FAILED, "Precondition failed", ex.getMessage(),
				request);
	}

	@ExceptionHandler(TransitionForbiddenException.class)
	ProblemDetail handleTransitionForbidden(TransitionForbiddenException ex, HttpServletRequest request) {
		return problem(HttpStatus.FORBIDDEN, ProblemTypes.TRANSITION_FORBIDDEN, "Transition not permitted for this role",
				ex.getMessage(), request);
	}

	@ExceptionHandler(MissingReasonException.class)
	ProblemDetail handleMissingReason(MissingReasonException ex, HttpServletRequest request) {
		return problem(HttpStatus.BAD_REQUEST, ProblemTypes.MISSING_REASON, "A reason is required", ex.getMessage(),
				request);
	}

	@ExceptionHandler(InvalidRequestException.class)
	ProblemDetail handleInvalidRequest(InvalidRequestException ex, HttpServletRequest request) {
		return ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, ProblemTypes.VALIDATION_ERROR, "Validation failed",
				"The request has invalid fields.", request.getRequestURI(),
				List.of(new FieldViolation(ex.getField(), ex.getMessage())));
	}

	@ExceptionHandler(InvalidPagingException.class)
	ProblemDetail handleInvalidPaging(InvalidPagingException ex, HttpServletRequest request) {
		return ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, ProblemTypes.VALIDATION_ERROR, "Validation failed",
				"The request has invalid paging parameters.", request.getRequestURI(),
				List.of(new FieldViolation(ex.getField(), ex.getMessage())));
	}

	@ExceptionHandler(InvalidFilterException.class)
	ProblemDetail handleInvalidFilter(InvalidFilterException ex, HttpServletRequest request) {
		return ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, ProblemTypes.VALIDATION_ERROR, "Validation failed",
				"The request has invalid filter parameters.", request.getRequestURI(),
				List.of(new FieldViolation(ex.getField(), ex.getMessage())));
	}

	@ExceptionHandler(InvalidFileException.class)
	ProblemDetail handleInvalidFile(InvalidFileException ex, HttpServletRequest request) {
		return ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, ProblemTypes.VALIDATION_ERROR, "Validation failed",
				"The uploaded file is not acceptable.", request.getRequestURI(),
				List.of(new FieldViolation(UPLOAD_FIELD, ex.getMessage())));
	}

	@ExceptionHandler(FileTooLargeException.class)
	ProblemDetail handleFileTooLarge(FileTooLargeException ex, HttpServletRequest request) {
		return problem(HttpStatus.PAYLOAD_TOO_LARGE, ProblemTypes.PAYLOAD_TOO_LARGE, "Payload too large",
				ex.getMessage(), request);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	ProblemDetail handleConstraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
		Map<String, TreeSet<String>> byField = new TreeMap<>();
		for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
			byField.computeIfAbsent(lastNode(violation.getPropertyPath()), key -> new TreeSet<>())
					.add(violation.getMessage());
		}
		return validationProblem(byField, request.getRequestURI());
	}

	@ExceptionHandler(AccessDeniedException.class)
	ProblemDetail handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
		return problem(HttpStatus.FORBIDDEN, ProblemTypes.ACCESS_DENIED, "Access denied",
				"You are not allowed to perform this operation.", request);
	}

	@ExceptionHandler(AuthenticationException.class)
	ProblemDetail handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
		return problem(HttpStatus.UNAUTHORIZED, ProblemTypes.UNAUTHENTICATED, "Authentication required",
				"Authentication is required to access this resource.", request);
	}

	/**
	 * Covers unique, foreign key and other integrity violations. The database message is never exposed.
	 */
	@ExceptionHandler(DataIntegrityViolationException.class)
	ProblemDetail handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
		LOG.debug("Data integrity violation on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return problem(HttpStatus.CONFLICT, ProblemTypes.DATA_CONFLICT, "Data conflict",
				"The request conflicts with existing data.", request);
	}

	@ExceptionHandler(OptimisticLockingFailureException.class)
	ProblemDetail handleOptimisticLock(OptimisticLockingFailureException ex, HttpServletRequest request) {
		return problem(HttpStatus.CONFLICT, ProblemTypes.CONCURRENT_MODIFICATION, "Concurrent modification",
				"The resource was modified by someone else. Reload it and try again.", request);
	}

	/**
	 * Last resort: a generic body, the cause stays in the log only.
	 */
	@ExceptionHandler(Exception.class)
	ProblemDetail handleUnexpected(Exception ex, HttpServletRequest request) {
		LOG.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
		return problem(HttpStatus.INTERNAL_SERVER_ERROR, ProblemTypes.INTERNAL_ERROR, "Internal server error",
				"An unexpected error occurred.", request);
	}

	@Override
	protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		Map<String, TreeSet<String>> byField = new TreeMap<>();
		for (ObjectError error : ex.getBindingResult().getAllErrors()) {
			String field = error instanceof FieldError fieldError ? fieldError.getField() : error.getObjectName();
			byField.computeIfAbsent(field, key -> new TreeSet<>()).add(messageOf(error));
		}
		return handleExceptionInternal(ex, validationProblem(byField, null), headers, HttpStatus.BAD_REQUEST, request);
	}

	@Override
	protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		Map<String, TreeSet<String>> byField = new TreeMap<>();
		for (ParameterValidationResult result : ex.getParameterValidationResults()) {
			if (result instanceof ParameterErrors parameterErrors) {
				for (FieldError error : parameterErrors.getFieldErrors()) {
					byField.computeIfAbsent(error.getField(), key -> new TreeSet<>()).add(messageOf(error));
				}
				continue;
			}
			String name = result.getMethodParameter().getParameterName();
			String field = name != null ? name : "parameter" + result.getMethodParameter().getParameterIndex();
			for (MessageSourceResolvable error : result.getResolvableErrors()) {
				byField.computeIfAbsent(field, key -> new TreeSet<>()).add(messageOf(error));
			}
		}
		return handleExceptionInternal(ex, validationProblem(byField, null), headers, HttpStatus.BAD_REQUEST, request);
	}

	/**
	 * An upload that exceeds the multipart limit of the servlet container. The limit itself is not echoed: it is a
	 * deployment setting.
	 */
	@Override
	protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		ProblemDetail problem = ProblemDetails.of(HttpStatus.PAYLOAD_TOO_LARGE, ProblemTypes.PAYLOAD_TOO_LARGE,
				"Payload too large", "The uploaded file is larger than the allowed size.", null);
		return handleExceptionInternal(ex, problem, headers, HttpStatus.PAYLOAD_TOO_LARGE, request);
	}

	/**
	 * Malformed JSON, wrong types and missing bodies. The parser message is not echoed: it can quote input and
	 * internal class names.
	 */
	@Override
	protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		ProblemDetail problem = ProblemDetails.of(HttpStatus.BAD_REQUEST, ProblemTypes.MALFORMED_REQUEST,
				"Malformed request", "The request body is missing or cannot be read.", null);
		return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
	}

	@Override
	protected ResponseEntity<Object> handleExceptionInternal(Exception ex, @Nullable Object body, HttpHeaders headers,
			HttpStatusCode statusCode, WebRequest request) {
		Object payload = body;
		if (payload == null && ex instanceof ErrorResponse errorResponse) {
			payload = errorResponse.updateAndGetBody(getMessageSource(), LocaleContextHolder.getLocale());
		}
		if (payload instanceof ProblemDetail problem) {
			ProblemDetails.complete(problem, instanceOf(request));
		}
		return super.handleExceptionInternal(ex, payload, headers, statusCode, request);
	}

	private static ProblemDetail problem(HttpStatus status, String type, String title, String detail,
			HttpServletRequest request) {
		return ProblemDetails.of(status, type, title, detail, request.getRequestURI());
	}

	private static ProblemDetail validationProblem(Map<String, TreeSet<String>> byField, @Nullable String instance) {
		List<FieldViolation> errors = new ArrayList<>();
		byField.forEach((field, messages) -> errors.add(new FieldViolation(field, String.join("; ", messages))));
		return ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, ProblemTypes.VALIDATION_ERROR, "Validation failed",
				"The request has invalid fields.", instance, errors);
	}

	private static String messageOf(MessageSourceResolvable error) {
		String message = error.getDefaultMessage();
		return message != null ? message : "is invalid";
	}

	private static String lastNode(Path path) {
		String last = "";
		for (Path.Node node : path) {
			if (node.getName() != null) {
				last = node.getName();
			}
		}
		return last;
	}

	@Nullable
	private static String instanceOf(WebRequest request) {
		return request instanceof ServletWebRequest servletRequest ? servletRequest.getRequest().getRequestURI() : null;
	}

}
