package com.epam.carrepair.repository;

import java.time.Instant;
import java.util.Optional;

import com.epam.carrepair.entity.Vehicle;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

/**
 * Soft-deleted vehicles are hidden only by the explicit {@code ...DeletedFalse} methods; plain {@code findById}
 * still returns them so historical orders stay readable.
 */
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

	/**
	 * Filter of {@link #searchLive}: live vehicles whose VIN or license plate starts with the given patterns. The
	 * patterns end with {@code %} and escape their own wildcards with {@code !}. Native SQL so that
	 * {@code PostgresIndexUsageIT} can {@code EXPLAIN} exactly this text: each prefix is answered by its pattern index
	 * ({@code idx_vehicle_vin_prefix}, {@code idx_vehicle_license_plate_prefix}).
	 */
	String SEARCH_FILTER_SQL = """
			from vehicle v
			where v.deleted = false
			  and (v.vin like :vinPattern escape '!' or v.license_plate like :platePattern escape '!')
			""";

	/** The page query of {@link #searchLive}, ordered by VIN (unique, so the order is stable). */
	String SEARCH_SQL = "select v.* " + SEARCH_FILTER_SQL + "order by v.vin";

	Optional<Vehicle> findByIdAndDeletedFalse(Long id);

	/**
	 * Live vehicles matching a VIN or license-plate prefix (search, Increment 25). Soft-deleted vehicles never match.
	 * The patterns must be built from normalised values (upper case) with {@code !} as the escape character; any sort of
	 * the pageable is ignored in favour of the VIN order.
	 */
	@Query(value = SEARCH_SQL, countQuery = "select count(*) " + SEARCH_FILTER_SQL, nativeQuery = true)
	Page<Vehicle> searchLive(@Param("vinPattern") String vinPattern, @Param("platePattern") String platePattern,
			Pageable pageable);

	/**
	 * Loads the vehicle with a pessimistic write lock ({@code SELECT ... FOR UPDATE}). A work order is created under
	 * this lock so that a concurrent ownership transfer, whose update of the vehicle row waits for it, cannot slip in
	 * between the "the vehicle belongs to this customer" check and the insert of the order. Must run inside the caller's
	 * transaction; the wait is bounded.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
	@Query("select v from Vehicle v where v.id = :id")
	Optional<Vehicle> findByIdForUpdate(@Param("id") Long id);

	/** The vehicle with this (normalised) VIN, soft-deleted or not: a VIN stays reserved after its vehicle is deleted. */
	Optional<Vehicle> findByVin(String vin);

	Page<Vehicle> findAllByDeletedFalse(Pageable pageable);

	Page<Vehicle> findByCustomerIdAndDeletedFalse(Long customerId, Pageable pageable);

	/**
	 * Soft-deletes every live vehicle of the customer in one statement and returns how many rows changed. The
	 * version is bumped by hand because bulk updates bypass optimistic locking.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update Vehicle v
			   set v.deleted = true, v.deletedAt = :deletedAt, v.version = v.version + 1
			 where v.customer.id = :customerId and v.deleted = false
			""")
	int softDeleteByCustomerId(@Param("customerId") Long customerId, @Param("deletedAt") Instant deletedAt);

}
