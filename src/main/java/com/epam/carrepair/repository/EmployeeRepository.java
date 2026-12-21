package com.epam.carrepair.repository;

import com.epam.carrepair.entity.Employee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * The paged {@code findAll(Pageable)} comes from {@link JpaRepository}'s paging support; the optional role and
 * active filters of the employee list are built as specifications because a nullable parameter in JPQL is not
 * portable between H2 and PostgreSQL.
 */
public interface EmployeeRepository extends JpaRepository<Employee, Long>, JpaSpecificationExecutor<Employee> {

}
