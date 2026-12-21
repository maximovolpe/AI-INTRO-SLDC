package com.epam.carrepair.entity;

import java.time.Instant;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Metadata of a photo attached to a work order; the file itself lives in the file store under {@code filePath}. */
@Entity
@Table(name = "work_order_photo")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkOrderPhoto {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "work_order_id", nullable = false, updatable = false)
	private WorkOrder workOrder;

	@Column(name = "file_path", nullable = false, length = 500)
	private String filePath;

	@Column(name = "content_type", nullable = false, length = 100)
	private String contentType;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "uploaded_by", nullable = false, updatable = false)
	private UserAccount uploadedBy;

	@Column(name = "uploaded_at", nullable = false)
	private Instant uploadedAt;

	public WorkOrderPhoto(WorkOrder workOrder, String filePath, String contentType, UserAccount uploadedBy,
			Instant uploadedAt) {
		this.workOrder = Objects.requireNonNull(workOrder, "workOrder");
		this.filePath = Objects.requireNonNull(filePath, "filePath");
		this.contentType = Objects.requireNonNull(contentType, "contentType");
		this.uploadedBy = Objects.requireNonNull(uploadedBy, "uploadedBy");
		this.uploadedAt = Objects.requireNonNull(uploadedAt, "uploadedAt");
	}

}
