package com.epam.carrepair.repository;

import java.util.Optional;

import com.epam.carrepair.entity.RepairService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** The paged {@code findAll(Pageable)} comes from {@link JpaRepository}'s paging support. */
public interface RepairServiceRepository extends JpaRepository<RepairService, Long> {

	Optional<RepairService> findByCode(String code);

	boolean existsByCode(String code);

	Page<RepairService> findByActive(boolean active, Pageable pageable);

}
