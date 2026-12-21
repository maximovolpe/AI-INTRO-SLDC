package com.epam.carrepair;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CarRepairStationApplication {

	// PostgreSQL rejects legacy JVM zone aliases such as "America/Buenos_Aires" sent by the driver.
	static {
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
	}

	public static void main(String[] args) {
		SpringApplication.run(CarRepairStationApplication.class, args);
	}

}
