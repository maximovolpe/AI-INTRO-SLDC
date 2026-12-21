package com.epam.carrepair.service.dto;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageResponseTest {

	@Test
	void carriesTheMetadataOfThePage() {
		PageImpl<String> page = new PageImpl<>(List.of("a", "b"), PageRequest.of(1, 2), 5);

		PageResponse<String> response = PageResponse.from(page);

		assertThat(response.content()).containsExactly("a", "b");
		assertThat(response.page()).isEqualTo(1);
		assertThat(response.size()).isEqualTo(2);
		assertThat(response.totalElements()).isEqualTo(5);
		assertThat(response.totalPages()).isEqualTo(3);
	}

	@Test
	void mapsTheContentAndKeepsTheMetadata() {
		PageImpl<Integer> page = new PageImpl<>(List.of(1, 2, 3), PageRequest.of(0, 3), 10);

		PageResponse<String> response = PageResponse.from(page, number -> "n" + number);

		assertThat(response.content()).containsExactly("n1", "n2", "n3");
		assertThat(response.totalElements()).isEqualTo(10);
		assertThat(response.totalPages()).isEqualTo(4);
	}

	@Test
	void describesAnEmptyResultWithZeroPages() {
		PageResponse<String> response = PageResponse.from(new PageImpl<>(List.<String>of(), PageRequest.of(0, 20), 0));

		assertThat(response.content()).isEmpty();
		assertThat(response.totalElements()).isZero();
		assertThat(response.totalPages()).isZero();
	}

	@Test
	void copiesTheContentDefensively() {
		List<String> source = new ArrayList<>(List.of("a"));
		PageResponse<String> response = new PageResponse<>(source, 0, 20, 1, 1);

		source.add("b");

		assertThat(response.content()).containsExactly("a");
		assertThatThrownBy(() -> response.content().add("c")).isInstanceOf(UnsupportedOperationException.class);
	}

}
