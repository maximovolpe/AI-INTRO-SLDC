package com.epam.carrepair.repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.epam.carrepair.entity.AuditLogEntry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Picked up by Spring Data as the implementation of {@link AuditLogSearch} (name of the fragment plus {@code Impl}).
 * It only reads.
 */
@RequiredArgsConstructor
class AuditLogSearchImpl implements AuditLogSearch {

	private final EntityManager entityManager;

	@Override
	public Page<AuditLogEntry> search(String entityType, Long entityId, String actorUsername, Instant from, Instant to,
			Pageable pageable) {
		CriteriaBuilder builder = entityManager.getCriteriaBuilder();

		CriteriaQuery<Long> countQuery = builder.createQuery(Long.class);
		Root<AuditLogEntry> countRoot = countQuery.from(AuditLogEntry.class);
		countQuery.select(builder.count(countRoot))
				.where(predicates(builder, countRoot, entityType, entityId, actorUsername, from, to));
		long total = entityManager.createQuery(countQuery).getSingleResult();
		if (total == 0) {
			return new PageImpl<>(List.of(), pageable, 0);
		}

		CriteriaQuery<AuditLogEntry> query = builder.createQuery(AuditLogEntry.class);
		Root<AuditLogEntry> root = query.from(AuditLogEntry.class);
		query.select(root)
				.where(predicates(builder, root, entityType, entityId, actorUsername, from, to))
				.orderBy(orders(builder, root, pageable.getSort()));
		TypedQuery<AuditLogEntry> typed = entityManager.createQuery(query);
		typed.setFirstResult((int) pageable.getOffset());
		typed.setMaxResults(pageable.getPageSize());
		return new PageImpl<>(typed.getResultList(), pageable, total);
	}

	private static Predicate[] predicates(CriteriaBuilder builder, Root<AuditLogEntry> root, String entityType,
			Long entityId, String actorUsername, Instant from, Instant to) {
		List<Predicate> predicates = new ArrayList<>();
		if (entityType != null) {
			predicates.add(builder.equal(root.get("entityType"), entityType));
		}
		if (entityId != null) {
			predicates.add(builder.equal(root.get("entityId"), entityId));
		}
		if (actorUsername != null) {
			predicates.add(builder.equal(root.get("actorUsername"), actorUsername));
		}
		if (from != null) {
			predicates.add(builder.greaterThanOrEqualTo(root.<Instant>get("occurredAt"), from));
		}
		if (to != null) {
			predicates.add(builder.lessThanOrEqualTo(root.<Instant>get("occurredAt"), to));
		}
		return predicates.toArray(Predicate[]::new);
	}

	private static List<Order> orders(CriteriaBuilder builder, Root<AuditLogEntry> root, Sort sort) {
		List<Order> orders = new ArrayList<>();
		for (Sort.Order order : sort) {
			orders.add(order.isAscending() ? builder.asc(root.get(order.getProperty()))
					: builder.desc(root.get(order.getProperty())));
		}
		return orders;
	}

}
