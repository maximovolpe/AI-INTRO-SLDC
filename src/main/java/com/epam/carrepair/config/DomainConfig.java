package com.epam.carrepair.config;

import com.epam.carrepair.domain.workorder.WorkOrderStateMachine;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes the pure-Java domain objects available for constructor injection; the domain package stays Spring-free. */
@Configuration
public class DomainConfig {

	@Bean
	WorkOrderStateMachine workOrderStateMachine() {
		return new WorkOrderStateMachine();
	}

}
