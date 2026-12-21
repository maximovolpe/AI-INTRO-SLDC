package com.epam.carrepair.service;

import java.time.Clock;
import java.util.Objects;

import com.epam.carrepair.domain.Normalisers;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Vehicle;
import com.epam.carrepair.repository.VehicleRepository;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.VehicleRequest;
import com.epam.carrepair.service.dto.VehicleResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Vehicles, their owner and the access rules around them. Rules kept here:
 * <ul>
 * <li>Writes are for ADMIN (the controller enforces the role). A vehicle always has an active owner: creating a vehicle
 * or moving it to a new owner locks the customer row first, so a concurrent soft-delete of that customer cannot miss
 * the new vehicle in its cascade.</li>
 * <li>Changing {@code customerId} on update is the ownership transfer. Work orders keep the customer they were placed
 * under ({@code work_order.customer_id} is immutable), so a transfer never rewrites history and a previous owner
 * keeps access to the orders placed under their name, but not to the vehicle.</li>
 * <li>VIN is unique across all vehicles, deleted ones included: the VIN of a deleted vehicle stays reserved (409 with
 * an explicit detail). License plates are not unique.</li>
 * <li>Deleting is a soft-delete and idempotent. A deleted vehicle cannot be changed (409), only read by ADMIN.</li>
 * <li>A CUSTOMER sees only the live vehicles they own now, decided from the database on every call, not from the token.
 * For anything else (another customer's vehicle, a deleted one, an unknown id) the answer is the same 403, so a
 * customer cannot tell whether a vehicle exists. A MECHANIC has no access.</li>
 * </ul>
 */
@Service
@Transactional
@RequiredArgsConstructor
public class VehicleService {

	private static final Logger LOG = LoggerFactory.getLogger(VehicleService.class);

	private final VehicleRepository vehicles;
	private final CustomerService customerService;
	private final CurrentActor actor;
	private final Clock clock;

	public VehicleResponse create(VehicleRequest request) {
		Customer owner = customerService.requireActiveForUpdate(request.customerId());
		String vin = Normalisers.vin(request.vin());
		requireVinFree(vin, null);
		Vehicle vehicle = new Vehicle(owner, request.make().strip(), request.model().strip(), vin,
				request.licensePlate());
		apply(vehicle, request);
		// Flushed so a VIN that was taken concurrently fails here (409 through the unique constraint), not at commit.
		vehicles.saveAndFlush(vehicle);
		LOG.info("Vehicle {} created for customer {}", vehicle.getId(), owner.getId());
		return toResponse(vehicle);
	}

	/**
	 * ADMIN: all live vehicles, optionally of one customer. CUSTOMER: only their own; asking for another customer's
	 * vehicles is denied. Deleted vehicles are never listed.
	 */
	@Transactional(readOnly = true)
	public PageResponse<VehicleResponse> list(Long customerId, Pageable pageable) {
		// The id breaks ties so that paging through equal sort values is stable.
		Pageable stable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				pageable.getSort().and(Sort.by("id")));
		Page<Vehicle> page = switch (actor.role()) {
			case ADMIN -> customerId == null ? vehicles.findAllByDeletedFalse(stable)
					: vehicles.findByCustomerIdAndDeletedFalse(customerId, stable);
			case CUSTOMER -> {
				Long own = actor.customerId();
				if (own == null || (customerId != null && !customerId.equals(own))) {
					throw denied();
				}
				yield vehicles.findByCustomerIdAndDeletedFalse(own, stable);
			}
			case MECHANIC -> throw denied();
		};
		return PageResponse.from(page, VehicleService::toResponse);
	}

	/** ADMIN: any vehicle, deleted ones included (the response says so). CUSTOMER: a live vehicle they own. */
	@Transactional(readOnly = true)
	public VehicleResponse get(Long id) {
		return toResponse(requireReadable(id));
	}

	/**
	 * The one access check for reading a vehicle or anything attached to it (its photo): ADMIN gets any vehicle (404
	 * when unknown), a CUSTOMER only a live vehicle they own now, a MECHANIC nothing. Every denial is the same 403.
	 * Returns the entity for use inside the caller's transaction only.
	 */
	@Transactional(readOnly = true)
	public Vehicle requireReadable(Long id) {
		return switch (actor.role()) {
			case ADMIN -> requireVehicle(id);
			case CUSTOMER -> vehicles.findById(id).filter(this::isLiveAndOwnedByCaller).orElseThrow(VehicleService::denied);
			case MECHANIC -> throw denied();
		};
	}

	/**
	 * Replaces every editable field. A different {@code customerId} transfers the vehicle: the new owner must exist and
	 * not be deleted. A deleted vehicle cannot be updated.
	 */
	public VehicleResponse update(Long id, VehicleRequest request) {
		Vehicle vehicle = requireLiveVehicle(id);
		if (!request.customerId().equals(vehicle.getCustomer().getId())) {
			Customer newOwner = customerService.requireActiveForUpdate(request.customerId());
			LOG.info("Vehicle {} transferred from customer {} to customer {}", id, vehicle.getCustomer().getId(),
					newOwner.getId());
			vehicle.setCustomer(newOwner);
		}
		String vin = Normalisers.vin(request.vin());
		if (!vin.equals(vehicle.getVin())) {
			requireVinFree(vin, id);
			vehicle.setVin(vin);
		}
		vehicle.setMake(request.make().strip());
		vehicle.setModel(request.model().strip());
		vehicle.setLicensePlate(request.licensePlate());
		apply(vehicle, request);
		vehicles.flush();
		LOG.info("Vehicle {} updated", id);
		return toResponse(vehicle);
	}

	/** Soft-deletes the vehicle. Idempotent: a vehicle that is already deleted is left as it is. Work orders stay. */
	public void delete(Long id) {
		Vehicle vehicle = requireVehicle(id);
		if (vehicle.isDeleted()) {
			LOG.debug("Vehicle {} was already deleted", id);
			return;
		}
		vehicle.markDeleted(clock.instant());
		vehicles.flush();
		LOG.info("Vehicle {} deleted", id);
	}

	/**
	 * The entry point for work orders that name a vehicle: it must exist (404) and not be deleted (409). Does no
	 * caller-based scoping, because only staff create orders.
	 */
	@Transactional(readOnly = true)
	public Vehicle requireActive(Long id) {
		return requireLiveVehicle(id);
	}

	/**
	 * Like {@link #requireActive(Long)}, but also takes a row lock on the vehicle until the surrounding transaction
	 * ends. Use it when the caller relies on who owns the vehicle (creating a work order for its owner): a concurrent
	 * transfer or soft-delete then waits, and a caller that arrives after one committed sees its result. Needs a
	 * read-write transaction.
	 */
	public Vehicle requireActiveForUpdate(Long id) {
		Vehicle vehicle = vehicles.findByIdForUpdate(id).orElseThrow(() -> ResourceNotFoundException.of("Vehicle", id));
		if (vehicle.isDeleted()) {
			throw new ConflictException("Vehicle " + id + " is deleted.");
		}
		return vehicle;
	}

	private Vehicle requireVehicle(Long id) {
		return vehicles.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Vehicle", id));
	}

	private Vehicle requireLiveVehicle(Long id) {
		Vehicle vehicle = requireVehicle(id);
		if (vehicle.isDeleted()) {
			throw new ConflictException("Vehicle " + id + " is deleted.");
		}
		return vehicle;
	}

	private void requireVinFree(String vin, Long ownId) {
		vehicles.findByVin(vin).filter(existing -> !Objects.equals(existing.getId(), ownId)).ifPresent(existing -> {
			throw new ConflictException(existing.isDeleted()
					? "VIN " + vin + " belongs to a deleted vehicle and stays reserved."
					: "A vehicle with VIN " + vin + " already exists.");
		});
	}

	private boolean isLiveAndOwnedByCaller(Vehicle vehicle) {
		Long own = actor.customerId();
		return !vehicle.isDeleted() && own != null && own.equals(vehicle.getCustomer().getId());
	}

	/** The fields that are copied the same way on create and on update. */
	private static void apply(Vehicle vehicle, VehicleRequest request) {
		vehicle.setModelYear(request.modelYear());
		vehicle.setMileage(request.mileage());
		vehicle.setColor(request.color() == null || request.color().isBlank() ? null : request.color().strip());
	}

	private static AccessDeniedException denied() {
		return new AccessDeniedException("Access is denied");
	}

	private static VehicleResponse toResponse(Vehicle vehicle) {
		return new VehicleResponse(vehicle.getId(), vehicle.getCustomer().getId(), vehicle.getMake(), vehicle.getModel(),
				vehicle.getModelYear(), vehicle.getVin(), vehicle.getLicensePlate(), vehicle.getMileage(),
				vehicle.getColor(), vehicle.isDeleted(), vehicle.getDeletedAt());
	}

}
