package com.epam.carrepair.service;

import com.epam.carrepair.domain.Normalisers;
import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.Part;
import com.epam.carrepair.repository.LineItemRepository;
import com.epam.carrepair.repository.PartRepository;
import com.epam.carrepair.service.dto.AdminPartResponse;
import com.epam.carrepair.service.dto.MechanicPartResponse;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.PartCreateRequest;
import com.epam.carrepair.service.dto.PartResponse;
import com.epam.carrepair.service.dto.PartUpdateRequest;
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
 * The parts price list. Rules kept here:
 * <ul>
 * <li>{@code sku} is unique, compared upper-case; a clash is a 409. Prices are stored with two decimals.</li>
 * <li>The purchase price is for ADMIN only. Which DTO a caller gets is decided in one place
 * ({@link #present(Part)}): ADMIN gets {@link AdminPartResponse}, MECHANIC gets {@link MechanicPartResponse} (a
 * type with no such field at all), any other role is denied. Writes are ADMIN only and always answer with the admin
 * variant.</li>
 * <li>Retiring a part is {@code active=false}: it stays readable and existing line items keep their snapshotted
 * price. Refusing new lines for an inactive part is enforced where lines are added (Increment 21).</li>
 * <li>Deleting is only possible while no line item refers to the part (409 otherwise); deactivate instead.</li>
 * </ul>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class PartCatalogService {

	private static final Logger LOG = LoggerFactory.getLogger(PartCatalogService.class);

	private final PartRepository parts;
	private final LineItemRepository lineItems;
	private final CurrentActor actor;

	public AdminPartResponse create(PartCreateRequest request) {
		requireAdmin();
		String sku = Normalisers.catalogCode(request.sku());
		requireSkuFree(sku, null);
		Part part = new Part(sku, request.name().strip(), request.purchasePrice(), request.salePrice());
		// Flushed so a SKU that was taken concurrently fails here (409 through the unique constraint), not at commit.
		parts.saveAndFlush(part);
		LOG.info("Part {} created with SKU {}", part.getId(), sku);
		return toAdminResponse(part);
	}

	@Transactional(readOnly = true)
	public PageResponse<PartResponse> list(Boolean active, Pageable pageable) {
		requireReader();
		// The id breaks ties so that paging through equal sort values is stable.
		Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				pageable.getSort().and(Sort.by("id")));
		Page<Part> page = active == null ? parts.findAll(stable) : parts.findByActive(active, stable);
		return PageResponse.from(page, this::present);
	}

	@Transactional(readOnly = true)
	public PartResponse get(Long id) {
		requireReader();
		return present(requirePart(id));
	}

	public AdminPartResponse update(Long id, PartUpdateRequest request) {
		requireAdmin();
		Part part = requirePart(id);
		String sku = Normalisers.catalogCode(request.sku());
		if (!sku.equals(part.getSku())) {
			requireSkuFree(sku, id);
		}
		part.setSku(sku);
		part.setName(request.name().strip());
		part.setPurchasePrice(request.purchasePrice());
		part.setSalePrice(request.salePrice());
		part.setActive(request.active());
		parts.flush();
		LOG.info("Part {} updated (active {})", id, request.active());
		return toAdminResponse(part);
	}

	public void delete(Long id) {
		requireAdmin();
		Part part = requirePart(id);
		if (lineItems.existsByPartId(id)) {
			throw referenced(id);
		}
		parts.delete(part);
		try {
			// Flushed so a line that appeared concurrently fails here (409), not at commit.
			parts.flush();
		}
		catch (DataIntegrityViolationException ex) {
			throw referenced(id);
		}
		LOG.info("Part {} deleted", id);
	}

	/**
	 * The single place that turns a part into a response for the caller. The switch has no default branch on purpose:
	 * a new role will not compile until someone decides what it may see.
	 */
	private PartResponse present(Part part) {
		return switch (actor.role()) {
			case ADMIN -> toAdminResponse(part);
			case MECHANIC -> new MechanicPartResponse(part.getId(), part.getSku(), part.getName(), part.getSalePrice(),
					part.isActive());
			case CUSTOMER -> throw new AccessDeniedException("Access is denied");
		};
	}

	private Part requirePart(Long id) {
		return parts.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Part", id));
	}

	private void requireSkuFree(String sku, Long ownId) {
		parts.findBySku(sku).filter(existing -> !existing.getId().equals(ownId)).ifPresent(existing -> {
			throw new ConflictException("A part with SKU " + sku + " already exists.");
		});
	}

	private static ConflictException referenced(Long id) {
		return new ConflictException("Part " + id + " is used by work order lines and cannot be deleted; "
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

	private static AdminPartResponse toAdminResponse(Part part) {
		return new AdminPartResponse(part.getId(), part.getSku(), part.getName(), part.getPurchasePrice(),
				part.getSalePrice(), part.isActive());
	}

}
