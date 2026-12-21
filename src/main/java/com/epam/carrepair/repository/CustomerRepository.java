package com.epam.carrepair.repository;

import java.util.Optional;

import com.epam.carrepair.entity.Customer;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

/**
 * Soft-deleted customers are hidden only by the explicit {@code ...DeletedFalse} methods; plain {@code findById}
 * still returns them so historical orders stay readable.
 */
public interface CustomerRepository extends JpaRepository<Customer, Long> {

	/**
	 * Filter of {@link #searchLiveByPhone}: live customers whose normalised phone matches either pattern. Two patterns so
	 * that a query typed without {@code +} also finds the {@code +}-prefixed stored form (Assumption 18); each is a
	 * prefix scan of {@code idx_customer_phone_prefix} on PostgreSQL. Native SQL so that {@code PostgresIndexUsageIT}
	 * can {@code EXPLAIN} exactly this text.
	 */
	String PHONE_SEARCH_FILTER_SQL = """
			from customer c
			where c.deleted = false
			  and (c.phone like :phonePattern escape '!' or c.phone like :plusPhonePattern escape '!')
			""";

	/** The page query of {@link #searchLiveByPhone}, ordered by name and then id. */
	String PHONE_SEARCH_SQL = "select c.* " + PHONE_SEARCH_FILTER_SQL + "order by c.full_name, c.id";

	/** Filter of {@link #searchLiveByName}: case-insensitive "contains" on the name; unindexed by design (Assumption 18). */
	String NAME_SEARCH_FILTER_SQL = """
			from customer c
			where c.deleted = false
			  and lower(c.full_name) like :namePattern escape '!'
			""";

	Optional<Customer> findByIdAndDeletedFalse(Long id);

	/**
	 * Live customers whose phone matches one of two prefix patterns (search, Increment 25). Soft-deleted customers never
	 * match. Patterns use {@code !} as the escape character; pass the same pattern twice when only one form applies. Any
	 * sort of the pageable is ignored in favour of name, then id.
	 */
	@Query(value = PHONE_SEARCH_SQL, countQuery = "select count(*) " + PHONE_SEARCH_FILTER_SQL, nativeQuery = true)
	Page<Customer> searchLiveByPhone(@Param("phonePattern") String phonePattern,
			@Param("plusPhonePattern") String plusPhonePattern, Pageable pageable);

	/**
	 * Live customers whose lower-cased name matches the pattern (search, Increment 25), for example {@code %smi%}.
	 * Soft-deleted customers never match. The pattern must be lower case and use {@code !} as the escape character.
	 */
	@Query(value = "select c.* " + NAME_SEARCH_FILTER_SQL + "order by c.full_name, c.id",
			countQuery = "select count(*) " + NAME_SEARCH_FILTER_SQL, nativeQuery = true)
	Page<Customer> searchLiveByName(@Param("namePattern") String namePattern, Pageable pageable);

	Page<Customer> findAllByDeletedFalse(Pageable pageable);

	/**
	 * Loads the customer with a pessimistic write lock ({@code SELECT ... FOR UPDATE}). Whoever attaches a new vehicle
	 * to a customer takes this lock, so a concurrent soft-delete of the customer (whose update of the customer row
	 * waits for it) cannot run its cascade over the vehicles before the new vehicle is committed. Must run inside the
	 * caller's transaction; the wait is bounded.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
	@Query("select c from Customer c where c.id = :id")
	Optional<Customer> findByIdForUpdate(@Param("id") Long id);

}
