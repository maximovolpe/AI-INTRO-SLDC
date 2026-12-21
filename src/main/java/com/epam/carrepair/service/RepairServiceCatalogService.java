package com.epam.carrepair.service;

import com.epam.carrepair.domain.Normalisers;
import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.RepairService;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.RepairServiceRepository;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.RepairServiceCreateRequest;
import com.epam.carrepair.service.dto.RepairServiceResponse;
import com.epam.carrepair.service.dto.RepairServiceUpdateRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The service price list (jobs the shop sells). Rules kept here:
 * <ul>
 * <li>{@code price} is a flat price per job, stored with two decimals; {@code standardHours} is informational and
 * must be greater than zero.</li>
 * <li>{@code code} is unique, compared upper-case; a clash is a 409.</li>
 * <li>Retiring an entry is {@code active=false}: it stays readable and existing line items keep their snapshotted
 * price. Refusing new lines for an inactive entry is enforced where lines are added (Increment 21).</li>
 * <li>Deleting is only possible while no line item refers to the entry (409 otherwise); deactivate instead.</li>
 * <li>Reading is for ADMIN and MECHANIC, writing for ADMIN only. The controller enforces this and the service checks
 * the role again.</li>
 * </ul>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class RepairServiceCatalogService {

	private static final Logger LOG = LoggerFactory.getLogger(RepairServiceCatalogService.class);

	private final RepairServiceRepository services;
	private final LineItemRepository lineItems;
	private final CurrentActor actor;

	public RepairServiceResponse create(RepairServiceCreateRequest request) {
		requireAdmin();
		String code = Normalisers.catalogCode(request.code());
		requireCodeFree(code, null);
		RepairService service = new RepairService(code, request.name().strip(), request.standardHours(),
				request.price());
		// Flushed so a code that was taken concurrently fails here (409 through the unique constraint), not at commit.
		services.saveAndFlush(service);
		LOG.info("Service {} created with code {}", service.getId(), code);
		return toResponse(service);
	}

	@Transactional(readOnly = true)
	public PageResponse<RepairServiceResponse> list(Boolean active, Pageable pageable) {
		requireReader();
		// The id breaks ties so that paging through equal sort values is stable.
		Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				pageable.getSort().and(Sort.by("id")));
		Page<RepairService> page = active == null ? services.findAll(stable) : services.findByActive(active, stable);
		return PageResponse.from(page, RepairServiceCatalogService::toResponse);
	}

	@Transactional(readOnly = true)
	public RepairServiceResponse get(Long id) {
		requireReader();
		return toResponse(requireService(id));
	}

	public RepairServiceResponse update(Long id, RepairServiceUpdateRequest request) {
		requireAdmin();
		RepairService service = requireService(id);
		String code = Normalisers.catalogCode(request.code());
		if (!code.equals(service.getCode())) {
			requireCodeFree(code, id);
		}
		service.setCode(code);
		service.setName(request.name().strip());
		service.setStandardHours(request.standardHours());
		service.setPrice(request.price());
		service.setActive(request.active());
		services.flush();
		LOG.info("Service {} updated (active {})", id, request.active());
		return toResponse(service);
	}

	public void delete(Long id) {
		requireAdmin();
		RepairService service = requireService(id);
		if (lineItems.existsByServiceId(id)) {
			throw referenced(id);
		}
		services.delete(service);
		try {
			// Flushed so a line that appeared concurrently fails here (409), not at commit.
			services.flush();
		}
		catch (DataIntegrityViolationException ex) {
			throw referenced(id);
		}
		LOG.info("Service {} deleted", id);
	}

	private RepairService requireService(Long id) {
		return services.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Service", id));
	}

	private void requireCodeFree(String code, Long ownId) {
		services.findByCode(code).filter(existing -> !existing.getId().equals(ownId)).ifPresent(existing -> {
			throw new ConflictException("A service with code " + code + " already exists.");
		});
	}

	private static ConflictException referenced(Long id) {
		return new ConflictException("Service " + id + " is used by work order lines and cannot be deleted; "
				+ "deactivate it instead.");
	}

	private void requireReader() {
		Role role = actor.role();
		if (role != Role.ADMIN && role != Role.MECHANIC) {
			throw new AccessDeniedException("Access is denied");
		}
	}

	private void requireAdmin() {
		if (actor.role() != Role.ADMIN) {
			throw new AccessDeniedException("Access is denied");
		}
	}

	private static RepairServiceResponse toResponse(RepairService service) {
		return new RepairServiceResponse(service.getId(), service.getCode(), service.getName(),
				service.getStandardHours(), service.getPrice(), service.isActive());
	}

}
