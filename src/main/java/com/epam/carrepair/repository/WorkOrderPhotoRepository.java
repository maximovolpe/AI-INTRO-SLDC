package com.epam.carrepair.repository;

import java.util.Optional;

import com.epam.carrepair.entity.WorkOrderPhoto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkOrderPhotoRepository extends JpaRepository<WorkOrderPhoto, Long> {

	@EntityGraph(attributePaths = "uploadedBy")
	Page<WorkOrderPhoto> findByWorkOrderId(Long workOrderId, Pageable pageable);

	/** Scoped lookup so a photo id from another order is never found through this order. */
	Optional<WorkOrderPhoto> findByIdAndWorkOrderId(Long id, Long workOrderId);

	/** True when the login uploaded any photo; such an account cannot be deleted. */
	boolean existsByUploadedById(Long accountId);

}
