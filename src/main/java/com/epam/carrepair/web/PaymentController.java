package com.epam.carrepair.web;

import java.util.Set;

import com.epam.carrepair.service.audit.AuditRecord;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.PaymentChangeResponse;
import com.epam.carrepair.service.dto.PaymentRequest;
import com.epam.carrepair.service.dto.PaymentResponse;
import com.epam.carrepair.service.workorder.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/work-orders/{id}/payments")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "Payments on a work order. Only an ADMIN records, corrects or removes them, and only "
		+ "while the order is Ready; an ADMIN and the customer the order was placed under can list them. A MECHANIC has no "
		+ "access. Every write answers with the payment and the order, so the client gets the new outstanding balance in "
		+ "the same response.")
public class PaymentController {

	private static final String PROBLEM_JSON = "application/problem+json";
	private static final Set<String> SORT_FIELDS = Set.of("paidAt", "amount");
	private static final Sort DEFAULT_SORT = Sort.by(Sort.Direction.DESC, "paidAt");

	private final PaymentService paymentService;

	@PostMapping
	@PreAuthorize("hasRole('ADMIN')")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Record a payment", description = "Records a payment of amount (above zero, at most two decimals) "
			+ "against the order, stamped with the server time and the caller's login. The amount may not exceed the "
			+ "outstanding balance (409), so the balance never goes below zero; two simultaneous payments are applied one "
			+ "after the other and the second is checked against the first. Only while the order is Ready (409 otherwise). "
			+ "Audited as PAYMENT_RECORDED.")
	@ApiResponse(responseCode = "201", description = "Payment recorded; the body has the payment and the order with its new balance")
	@ApiResponse(responseCode = "400", description = "Missing, zero, negative or over-precise amount",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is not Ready, or the amount exceeds the outstanding balance",
			content = @Content(mediaType = PROBLEM_JSON))
	public PaymentChangeResponse record(@PathVariable Long id, @Valid @RequestBody PaymentRequest request) {
		return paymentService.record(id, request);
	}

	@PutMapping("/{paymentId}")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Correct a payment", description = "Replaces the amount of a payment. A lower amount is always "
			+ "accepted (so an order that became overpaid after a line was removed can be corrected); a higher one only if "
			+ "the order total still covers it together with the other payments (409). Only while the order is Ready. "
			+ "Sending the current amount changes nothing. Audited as PAYMENT_UPDATED with the old and new amount.")
	@ApiResponse(responseCode = "200", description = "Payment corrected; the body has the payment and the order with its new balance")
	@ApiResponse(responseCode = "400", description = "Missing, zero, negative or over-precise amount",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order, or a payment that does not belong to this order",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is not Ready, or the new amount does not fit the order total",
			content = @Content(mediaType = PROBLEM_JSON))
	public PaymentChangeResponse update(@PathVariable Long id, @PathVariable Long paymentId,
			@Valid @RequestBody PaymentRequest request) {
		return paymentService.update(id, paymentId, request);
	}

	@DeleteMapping("/{paymentId}")
	@PreAuthorize("hasRole('ADMIN')")
	@Operation(summary = "Remove a payment", description = "Removes a payment, always accepted while the order is Ready. "
			+ "The reason is mandatory (not blank, at most 1000 characters) and is written to the audit entry "
			+ "PAYMENT_DELETED. Answers with the removed payment and the order with its new balance.")
	@ApiResponse(responseCode = "200", description = "Payment removed; the body has the removed payment and the order with its new balance")
	@ApiResponse(responseCode = "400", description = "Missing, blank or too long reason", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "Caller is not an ADMIN", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order, or a payment that does not belong to this order",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "409", description = "The order is not Ready", content = @Content(mediaType = PROBLEM_JSON))
	public PaymentChangeResponse delete(@PathVariable Long id, @PathVariable Long paymentId,
			@RequestParam @NotBlank @Size(max = AuditRecord.MAX_REASON_LENGTH) String reason) {
		return paymentService.delete(id, paymentId, reason);
	}

	@GetMapping
	@PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
	@Operation(summary = "List the payments of an order", description = "Paged, newest first. Sort by paidAt or amount "
			+ "(default paidAt,desc). An ADMIN gets any order's payments, with the login that recorded each; the customer the "
			+ "order was placed under (whoever owns the vehicle today) gets them without the login. For an order a CUSTOMER "
			+ "may not see, including an unknown id, the answer is the same 403. A MECHANIC has no access.")
	@ApiResponse(responseCode = "200", description = "A page of payments")
	@ApiResponse(responseCode = "400", description = "Invalid paging or sort parameters", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "401", description = "Missing or invalid token", content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "403", description = "A MECHANIC, or a CUSTOMER the order was not placed under",
			content = @Content(mediaType = PROBLEM_JSON))
	@ApiResponse(responseCode = "404", description = "Unknown order (ADMIN only)", content = @Content(mediaType = PROBLEM_JSON))
	public PageResponse<PaymentResponse> list(@PathVariable Long id, @RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
		return paymentService.list(id, PageRequests.of(page, size, sort, SORT_FIELDS, DEFAULT_SORT));
	}

}
