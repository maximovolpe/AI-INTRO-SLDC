package com.epam.carrepair.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.entity.UserAccount;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

/**
 * Lookups used at login fetch the employee together with the account, because the open-in-view setting is off and
 * the caller must read the employee outside a session.
 */
public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

	@EntityGraph(attributePaths = "employee")
	Optional<UserAccount> findByUsername(String username);

	@EntityGraph(attributePaths = "employee")
	Optional<UserAccount> findByEmployeeId(Long employeeId);

	/** The logins of several employees in one query, for list endpoints. */
	@EntityGraph(attributePaths = "employee")
	List<UserAccount> findByEmployeeIdIn(Collection<Long> employeeIds);

	Optional<UserAccount> findByCustomerId(Long customerId);

	/** The logins of several customers in one query, for list endpoints. */
	List<UserAccount> findByCustomerIdIn(Collection<Long> customerIds);

	boolean existsByUsername(String username);

	boolean existsByEmployeeId(Long employeeId);

	boolean existsByCustomerId(Long customerId);

	/**
	 * Locks every enabled account of the role ({@code SELECT ... FOR UPDATE}) and returns it. Operations that can
	 * remove the last enabled administrator call this first, so two of them can never both see "there is another
	 * one" and then both proceed: the second waits for the first to commit and then sees its result. It must run
	 * inside the caller's transaction, before the affected accounts are loaded, because an entity that is already in
	 * the persistence context is not refreshed. The wait is bounded so a stuck holder fails the request.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
	@Query("select a from UserAccount a where a.role = :role and a.enabled = true")
	List<UserAccount> findEnabledByRoleForUpdate(@Param("role") Role role);

}
