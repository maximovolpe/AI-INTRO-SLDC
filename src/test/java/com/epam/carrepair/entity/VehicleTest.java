package com.epam.carrepair.entity;

import java.time.Instant;

import com.epam.carrepair.support.TestData;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VehicleTest {

	private static final Instant LATER = TestData.NOW.plusSeconds(3600);

	@Test
	void upperCasesVinAndPlateWhenCreated() {
		Vehicle vehicle = TestData.vehicle(TestData.customer().build())
				.vin(" jtdkn3du0a0000001 ").licensePlate("abc-1234").build();

		assertThat(vehicle.getVin()).isEqualTo("JTDKN3DU0A0000001");
		assertThat(vehicle.getLicensePlate()).isEqualTo("ABC-1234");
	}

	@Test
	void upperCasesVinAndPlateWhenChanged() {
		Vehicle vehicle = TestData.vehicle(TestData.customer().build()).build();

		vehicle.setVin("1hgcm82633a004352");
		vehicle.setLicensePlate(" xyz 789");

		assertThat(vehicle.getVin()).isEqualTo("1HGCM82633A004352");
		assertThat(vehicle.getLicensePlate()).isEqualTo("XYZ 789");
	}

	@Test
	void transfersOwnershipToAnotherCustomer() {
		Customer previous = TestData.customer().build();
		Customer next = TestData.customer().fullName("Bob Example").build();
		Vehicle vehicle = TestData.vehicle(previous).build();

		vehicle.setCustomer(next);

		assertThat(vehicle.getCustomer()).isSameAs(next);
	}

	@Test
	void rejectsRemovingTheOwner() {
		Vehicle vehicle = TestData.vehicle(TestData.customer().build()).build();

		assertThatThrownBy(() -> vehicle.setCustomer(null)).isInstanceOf(NullPointerException.class);
	}

	@Test
	void keepsTheFirstDeletionTimeWhenDeletedTwice() {
		Vehicle vehicle = TestData.vehicle(TestData.customer().build()).build();

		vehicle.markDeleted(LATER);
		vehicle.markDeleted(LATER.plusSeconds(60));

		assertThat(vehicle.isDeleted()).isTrue();
		assertThat(vehicle.getDeletedAt()).isEqualTo(LATER);
	}

	@Test
	void startsLive() {
		Vehicle vehicle = TestData.vehicle(TestData.customer().build()).build();

		assertThat(vehicle.isDeleted()).isFalse();
		assertThat(vehicle.getDeletedAt()).isNull();
	}

}
