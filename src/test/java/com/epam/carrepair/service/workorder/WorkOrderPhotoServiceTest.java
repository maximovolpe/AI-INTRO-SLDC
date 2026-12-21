package com.epam.carrepair.service.workorder;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.epam.carrepair.domain.Role;
import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import com.epam.carrepair.domain.workorder.WorkOrderStatus;
import com.epam.carrepair.entity.Customer;
import com.epam.carrepair.entity.Employee;
import com.epam.carrepair.entity.UserAccount;
import com.epam.carrepair.entity.Vehicle;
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
import com.epam.carrepair.service.storage.InvalidFileException;
import com.epam.carrepair.service.storage.StoredContent;
import com.epam.carrepair.service.storage.StoredFile;
import com.epam.carrepair.support.TestData;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Rules of {@link WorkOrderPhotoService} without a database or files. The transaction is simulated by turning on
 * synchronization by hand and calling {@code afterCompletion} as the transaction manager would; the real flow runs in
 * {@code WorkOrderPhotoIT}.
 */
@ExtendWith(MockitoExtension.class)
class WorkOrderPhotoServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
	private static final long ORDER_ID = 100L;
	private static final long PHOTO_ID = 500L;
	private static final long MECHANIC_ID = 20L;
	private static final long OTHER_MECHANIC_ID = 21L;
	private static final long CUSTOMER_ID = 10L;
	private static final long ACCOUNT_ID = 900L;
	private static final String KEY = "22222222-2222-4222-8222-222222222222.png";

	@Mock
	private WorkOrderService workOrderService;
	@Mock
	private WorkOrderRepository workOrders;
	@Mock
	private WorkOrderPhotoRepository photos;
	@Mock
	private UserAccountRepository accounts;
	@Mock
	private FileStorageService storage;
	@Mock
	private CurrentActor actor;
	@Mock
	private EntityManager entityManager;

	private WorkOrderPhotoService service;
	private WorkOrder order;
	private UserAccount mechanicAccount;
	private final InputStream content = new ByteArrayInputStream(new byte[] {1, 2, 3});

	@BeforeEach
	void createServiceAndAnInProgressOrder() {
		service = new WorkOrderPhotoService(workOrderService, new WorkOrderAccessPolicy(actor), new WorkOrderStateMachine(),
				workOrders, photos, accounts, storage, actor, Clock.fixed(NOW, ZoneOffset.UTC), entityManager);
		Customer customer = withId(TestData.customer().build(), CUSTOMER_ID);
		Vehicle vehicle = withId(TestData.vehicle(customer).build(), 30L);
		Employee admin = withId(TestData.employee().role(Role.ADMIN).build(), 1L);
		Employee mechanic = withId(TestData.employee().build(), MECHANIC_ID);
		mechanicAccount = withId(TestData.accountFor(mechanic, "mario"), ACCOUNT_ID);
		order = withId(TestData.workOrder(customer, vehicle, admin), ORDER_ID);
		order.setMechanic(mechanic);
		order.setStatus(WorkOrderStatus.IN_PROGRESS);

		lenient().when(workOrderService.loadForUpdate(ORDER_ID)).thenReturn(order);
		lenient().when(workOrders.findById(ORDER_ID)).thenReturn(Optional.of(order));
		lenient().when(accounts.findById(ACCOUNT_ID)).thenReturn(Optional.of(mechanicAccount));
		lenient().when(photos.saveAndFlush(any(WorkOrderPhoto.class))).thenAnswer(call -> withId(call.getArgument(0), PHOTO_ID));
		lenient().when(actor.role()).thenReturn(Role.MECHANIC);
		lenient().when(actor.employeeId()).thenReturn(MECHANIC_ID);
		lenient().when(actor.accountId()).thenReturn(ACCOUNT_ID);
		TransactionSynchronizationManager.initSynchronization();
	}

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	// upload

	@Test
	void storesTheFileSavesTheRowWithTheRecognisedTypeAndUploaderAndMovesTheVersion() {
		when(storage.store(content)).thenReturn(new StoredFile(KEY, "image/png", 3));

		WorkOrderPhotoResponse response = service.upload(ORDER_ID, content);

		ArgumentCaptor<WorkOrderPhoto> saved = ArgumentCaptor.forClass(WorkOrderPhoto.class);
		verify(photos).saveAndFlush(saved.capture());
		assertThat(saved.getValue().getFilePath()).isEqualTo(KEY);
		assertThat(saved.getValue().getContentType()).isEqualTo("image/png");
		assertThat(saved.getValue().getUploadedBy()).isSameAs(mechanicAccount);
		assertThat(saved.getValue().getUploadedAt()).isEqualTo(NOW);
		assertThat(response).isEqualTo(new WorkOrderPhotoResponse(PHOTO_ID, "image/png", NOW, "mario"));
		verify(workOrderService).loadForUpdate(ORDER_ID);
		verify(entityManager).lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
	}

	@Test
	void keepsTheFileWhenTheTransactionCommitsAndDeletesItWhenItRollsBack() {
		when(storage.store(content)).thenReturn(new StoredFile(KEY, "image/png", 3));
		service.upload(ORDER_ID, content);

		complete(TransactionSynchronization.STATUS_COMMITTED);
		verify(storage, never()).delete(any());

		complete(TransactionSynchronization.STATUS_ROLLED_BACK);
		verify(storage).delete(KEY);
	}

	@Test
	void storesNothingWhenTheFileIsNotAnImage() {
		when(storage.store(content)).thenThrow(new InvalidFileException("not an image"));

		assertThatThrownBy(() -> service.upload(ORDER_ID, content)).isInstanceOf(InvalidFileException.class);

		verify(photos, never()).saveAndFlush(any());
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(value = WorkOrderStatus.class, names = {"PAID", "CLOSED", "CANCELLED"})
	void refusesAnUploadWith409OnceTheOrderIsPaidAndWritesNoFile(WorkOrderStatus status) {
		order.setStatus(status);

		assertThatThrownBy(() -> service.upload(ORDER_ID, content))
				.isInstanceOf(ConflictException.class)
				.hasMessageContaining(status.name());

		verifyNoInteractions(storage);
	}

	@Test
	void refusesAnotherMechanicAndACustomerBeforeAnyFileIsWritten() {
		when(actor.employeeId()).thenReturn(OTHER_MECHANIC_ID);
		assertThatThrownBy(() -> service.upload(ORDER_ID, content)).isInstanceOf(AccessDeniedException.class);

		when(actor.role()).thenReturn(Role.CUSTOMER);
		lenient().when(actor.customerId()).thenReturn(CUSTOMER_ID);
		assertThatThrownBy(() -> service.upload(ORDER_ID, content)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(storage);
	}

	@Test
	void refusesAnUploadWith409WhenTheLoginNoLongerExists() {
		when(accounts.findById(ACCOUNT_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.upload(ORDER_ID, content)).isInstanceOf(ConflictException.class);

		verifyNoInteractions(storage);
	}

	@Test
	void refusesToUploadOutsideATransaction() {
		TransactionSynchronizationManager.clearSynchronization();

		assertThatThrownBy(() -> service.upload(ORDER_ID, content)).isInstanceOf(IllegalStateException.class);

		verifyNoInteractions(storage);
	}

	// read

	@Test
	void listsThePhotosOfTheOrderWithTheIdAsTieBreaker() {
		WorkOrderPhoto photo = withId(TestData.photo(order, KEY, mechanicAccount), PHOTO_ID);
		Pageable requested = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "uploadedAt"));
		Pageable expected = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "uploadedAt").and(Sort.by(Sort.Direction.DESC, "id")));
		when(photos.findByWorkOrderId(ORDER_ID, expected)).thenReturn(new PageImpl<>(List.of(photo), expected, 1));

		PageResponse<WorkOrderPhotoResponse> page = service.list(ORDER_ID, requested);

		assertThat(page.content()).containsExactly(new WorkOrderPhotoResponse(PHOTO_ID, "image/jpeg", TestData.NOW, "mario"));
		assertThat(page.totalElements()).isEqualTo(1);
	}

	@Test
	void readsTheFileOfAPhotoOfTheOrder() {
		WorkOrderPhoto photo = withId(TestData.photo(order, KEY, mechanicAccount), PHOTO_ID);
		when(photos.findByIdAndWorkOrderId(PHOTO_ID, ORDER_ID)).thenReturn(Optional.of(photo));
		StoredContent stored = new StoredContent("image/png", new byte[] {9});
		when(storage.read(KEY)).thenReturn(Optional.of(stored));

		assertThat(service.read(ORDER_ID, PHOTO_ID)).isSameAs(stored);
	}

	@Test
	void answers404ForAPhotoOfAnotherOrderAndForAVanishedFile() {
		when(photos.findByIdAndWorkOrderId(PHOTO_ID, ORDER_ID)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.read(ORDER_ID, PHOTO_ID)).isInstanceOf(ResourceNotFoundException.class);

		WorkOrderPhoto photo = withId(TestData.photo(order, KEY, mechanicAccount), PHOTO_ID);
		when(photos.findByIdAndWorkOrderId(PHOTO_ID, ORDER_ID)).thenReturn(Optional.of(photo));
		when(storage.read(KEY)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.read(ORDER_ID, PHOTO_ID)).isInstanceOf(ResourceNotFoundException.class);
	}

	@Test
	void refusesACustomerAndAnotherMechanicEveryRead() {
		when(actor.employeeId()).thenReturn(OTHER_MECHANIC_ID);
		assertThatThrownBy(() -> service.list(ORDER_ID, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.read(ORDER_ID, PHOTO_ID)).isInstanceOf(AccessDeniedException.class);

		when(actor.role()).thenReturn(Role.CUSTOMER);
		assertThatThrownBy(() -> service.list(ORDER_ID, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> service.read(ORDER_ID, PHOTO_ID)).isInstanceOf(AccessDeniedException.class);

		verifyNoInteractions(photos, storage);
	}

	@Test
	void answers404ToAnAdminAndTheUniform403ToAMechanicForAnUnknownOrder() {
		when(workOrders.findById(999L)).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.list(999L, PageRequest.of(0, 20))).isInstanceOf(AccessDeniedException.class);

		when(actor.role()).thenReturn(Role.ADMIN);
		assertThatThrownBy(() -> service.list(999L, PageRequest.of(0, 20))).isInstanceOf(ResourceNotFoundException.class);
	}

	// delete

	@Test
	void deletesTheRowNowAndTheFileOnlyAfterTheCommit() {
		when(actor.role()).thenReturn(Role.ADMIN);
		WorkOrderPhoto photo = withId(TestData.photo(order, KEY, mechanicAccount), PHOTO_ID);
		when(photos.findByIdAndWorkOrderId(PHOTO_ID, ORDER_ID)).thenReturn(Optional.of(photo));

		service.delete(ORDER_ID, PHOTO_ID);

		verify(photos).delete(photo);
		verify(storage, never()).delete(any());
		verify(entityManager).lock(order, LockModeType.PESSIMISTIC_FORCE_INCREMENT);

		complete(TransactionSynchronization.STATUS_ROLLED_BACK);
		verify(storage, never()).delete(any());
		complete(TransactionSynchronization.STATUS_COMMITTED);
		verify(storage).delete(KEY);
	}

	@Test
	void letsAnAdminDeleteAPhotoOfAClosedOrder() {
		when(actor.role()).thenReturn(Role.ADMIN);
		order.setStatus(WorkOrderStatus.CLOSED);
		WorkOrderPhoto photo = withId(TestData.photo(order, KEY, mechanicAccount), PHOTO_ID);
		when(photos.findByIdAndWorkOrderId(PHOTO_ID, ORDER_ID)).thenReturn(Optional.of(photo));

		service.delete(ORDER_ID, PHOTO_ID);

		verify(photos).delete(photo);
	}

	@Test
	void refusesTheAssignedMechanicADelete() {
		assertThatThrownBy(() -> service.delete(ORDER_ID, PHOTO_ID)).isInstanceOf(AccessDeniedException.class);

		verify(photos, never()).delete(any());
		verify(photos, never()).findByIdAndWorkOrderId(any(), eq(ORDER_ID));
	}

	@Test
	void answers404WhenDeletingAPhotoThatIsNotOnThisOrder() {
		when(actor.role()).thenReturn(Role.ADMIN);
		when(photos.findByIdAndWorkOrderId(PHOTO_ID, ORDER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.delete(ORDER_ID, PHOTO_ID)).isInstanceOf(ResourceNotFoundException.class);

		verify(photos, never()).delete(any());
	}

	private static void complete(int status) {
		for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
			synchronization.afterCompletion(status);
		}
	}

	private static <T> T withId(T entity, long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
