package com.epam.carrepair.service.workorder;

import java.io.InputStream;
import java.time.Clock;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.WorkOrder;
import com.epam.carrepair.entity.WorkOrderPhoto;
import com.epam.carrepair.repository.UserAccountRepository;
import com.epam.carrepair.repository.WorkOrderPhotoRepository;
import com.epam.carrepair.repository.WorkOrderRepository;
import com.epam.carrepair.service.ConflictException;
import com.epam.carrepair.service.CurrentActor;
import com.epam.carrepair.service.ResourceNotFoundException;
import com.epam.carrepair.service.dto.PageResponse;
import com.epam.carrepair.service.dto.WorkOrderPhotoResponse;
import com.epam.carrepair.service.storage.FileStorageService;
import com.epam.carrepair.service.storage.StoredContent;
import com.epam.carrepair.service.storage.StoredFile;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Photos attached to a work order (staff only; customers never see them, Assumption 15). Rules kept here:
 * <ul>
 * <li><b>Who.</b> Uploading, listing and downloading: an ADMIN or the MECHANIC assigned to the order. Deleting: ADMIN
 * only. Any other mechanic gets the uniform 403, a customer always 403 (checked here as well as by the endpoint). An
 * unknown order is 404 for an ADMIN and the same 403 for anyone else.</li>
 * <li><b>When.</b> A photo is part of the diagnostics, so it can be added in the same window as the notes
 * ({@link WorkOrderStateMachine#isDiagnosticsEditableBy}: before Paid, 409 afterwards). An ADMIN can delete a photo in
 * any status, so a wrong or sensitive image can always be removed.</li>
 * <li><b>Files.</b> The file goes through {@link FileStorageService}: the type is recognised from the bytes (400 when
 * it is not a supported image), the size is bounded (413), the name is generated. The row keeps the key and the
 * recognised content type, and the login that uploaded it.</li>
 * <li><b>File and row together.</b> On upload the file is written first and deleted again if the transaction rolls
 * back, so no file is left without a row. On delete the row goes first and the file only after the commit, so a
 * rolled-back delete keeps a readable photo. A crash after the commit can leave an unreferenced file, which is
 * harmless.</li>
 * <li><b>Locking.</b> Uploads and deletes load the order with its write lock, like every change of an order or its
 * children, and move its version.</li>
 * </ul>
 * A photo id that belongs to another order is 404, as an unknown one: lookups are scoped to the order.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class WorkOrderPhotoService {

	private static final Logger LOG = LoggerFactory.getLogger(WorkOrderPhotoService.class);

	private final WorkOrderService workOrderService;
	private final WorkOrderAccessPolicy policy;
	private final WorkOrderStateMachine stateMachine;
	private final WorkOrderRepository workOrders;
	private final WorkOrderPhotoRepository photos;
	private final UserAccountRepository accounts;
	private final FileStorageService storage;
	private final CurrentActor actor;
	private final Clock clock;
	private final EntityManager entityManager;

	/**
	 * Attaches an image to the order. The stream is read but not closed.
	 *
	 * @throws com.epam.carrepair.service.storage.InvalidFileException if the content is not a supported image
	 * @throws com.epam.carrepair.service.storage.FileTooLargeException if the content exceeds the size limit
	 */
	public WorkOrderPhotoResponse upload(Long orderId, InputStream content) {
		requireTransaction();
		WorkOrder order = workOrderService.loadForUpdate(orderId);
		policy.assertCanModify(order);
		if (!stateMachine.isDiagnosticsEditableBy(actor.role(), order.getStatus())) {
			throw new ConflictException("Work order " + orderId + " is " + order.getStatus()
					+ "; photos can only be added before it is PAID.");
		}
		UserAccount uploader = uploadingAccount();
		StoredFile stored = storage.store(content);
		deleteWhenTheTransactionEnds(stored.key(), TransactionSynchronization.STATUS_ROLLED_BACK);
		WorkOrderPhoto photo = photos.saveAndFlush(
				new WorkOrderPhoto(order, stored.key(), stored.contentType(), uploader, clock.instant()));
		bumpVersion(order);
		LOG.info("Photo {} added to work order {} ({} bytes, {})", photo.getId(), orderId, stored.size(), stored.contentType());
		return toResponse(photo);
	}

	/** A page of the order's photos, newest first unless sorted otherwise. */
	@Transactional(readOnly = true)
	public PageResponse<WorkOrderPhotoResponse> list(Long orderId, Pageable pageable) {
		requireReadable(orderId);
		Page<WorkOrderPhoto> page = photos.findByWorkOrderId(orderId, withStableTail(pageable));
		return PageResponse.from(page, WorkOrderPhotoService::toResponse);
	}

	/**
	 * The image of one photo of the order.
	 *
	 * @throws ResourceNotFoundException if the order has no such photo, or its file is missing from the storage
	 */
	@Transactional(readOnly = true)
	public StoredContent read(Long orderId, Long photoId) {
		requireReadable(orderId);
		WorkOrderPhoto photo = findPhoto(orderId, photoId);
		return storage.read(photo.getFilePath()).orElseThrow(() -> {
			LOG.error("The file of photo {} of work order {} is missing from the storage", photoId, orderId);
			return ResourceNotFoundException.of("Photo", photoId);
		});
	}

	/** Removes a photo (ADMIN only); its file is deleted once the removal has committed. */
	public void delete(Long orderId, Long photoId) {
		requireTransaction();
		WorkOrder order = workOrderService.loadForUpdate(orderId);
		policy.assertCanModify(order);
		if (actor.role() != Role.ADMIN) {
			throw WorkOrderAccessPolicy.denied();
		}
		WorkOrderPhoto photo = findPhoto(orderId, photoId);
		photos.delete(photo);
		photos.flush();
		deleteWhenTheTransactionEnds(photo.getFilePath(), TransactionSynchronization.STATUS_COMMITTED);
		bumpVersion(order);
		LOG.info("Photo {} removed from work order {}", photoId, orderId);
	}

	/** Read access for the photo endpoints: never a customer, otherwise the order's read rule. */
	private void requireReadable(Long orderId) {
		Role role = actor.role();
		if (role == Role.CUSTOMER) {
			throw WorkOrderAccessPolicy.denied();
		}
		WorkOrder order = workOrders.findById(orderId).orElseThrow(() ->
				role == Role.ADMIN ? ResourceNotFoundException.of("Work order", orderId) : WorkOrderAccessPolicy.denied());
		policy.assertCanRead(order);
	}

	private WorkOrderPhoto findPhoto(Long orderId, Long photoId) {
		return photos.findByIdAndWorkOrderId(photoId, orderId)
				.orElseThrow(() -> ResourceNotFoundException.of("Photo", photoId));
	}

	private UserAccount uploadingAccount() {
		Long accountId = actor.accountId();
		return (accountId == null ? Optional.<UserAccount>empty() : accounts.findById(accountId))
				.orElseThrow(() -> new ConflictException("The signed-in account no longer exists, so it cannot upload a photo."));
	}

	/** Moves the order's version although only its children changed; pessimistic because the row is already write-locked. */
	private void bumpVersion(WorkOrder order) {
		entityManager.lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
		entityManager.flush();
	}

	/** The cleanup below hangs on the transaction, so without one a failure would leave an unreferenced file. */
	private static void requireTransaction() {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			throw new IllegalStateException("Work order photos can only be changed inside a transaction.");
		}
	}

	/** Deletes the file once the transaction has ended with the given outcome; an unknown outcome deletes nothing. */
	private void deleteWhenTheTransactionEnds(String key, int outcome) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status == outcome) {
					deleteQuietly(key);
				}
			}
		});
	}

	private void deleteQuietly(String key) {
		try {
			storage.delete(key);
		}
		catch (RuntimeException ex) {
			LOG.warn("Could not delete the unreferenced photo file {}", key, ex);
		}
	}

	private static WorkOrderPhotoResponse toResponse(WorkOrderPhoto photo) {
		return new WorkOrderPhotoResponse(photo.getId(), photo.getContentType(), photo.getUploadedAt(),
				photo.getUploadedBy().getUsername());
	}

	/** The id breaks ties, in the direction of the first sort order, so paging through equal times is stable. */
	private static Pageable withStableTail(Pageable pageable) {
		Sort sort = pageable.getSort();
		if (sort.isUnsorted() || sort.getOrderFor("id") != null) {
			return pageable;
		}
		Sort.Direction direction = sort.iterator().next().getDirection();
		return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort.and(Sort.by(direction, "id")));
	}

}
