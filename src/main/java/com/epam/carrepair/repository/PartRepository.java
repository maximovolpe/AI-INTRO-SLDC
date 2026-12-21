package com.epam.carrepair.repository;

import java.util.Optional;

import com.epam.carrepair.entity.Part;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PartRepository extends JpaRepository<Part, Long> {

	Optional<Part> findBySku(String sku);

	boolean existsBySku(String sku);

	Page<Part> findByActive(boolean active, Pageable pageable);

}
