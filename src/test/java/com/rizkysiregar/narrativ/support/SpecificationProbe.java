package com.rizkysiregar.narrativ.support;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.mockito.ArgumentCaptor;
import org.springframework.data.jpa.domain.Specification;

import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Runs a Spring Data {@link Specification} against mocked JPA criteria objects, so a test can see which conditions
 * a service builds from the filters it was given without a database. It proves the filters are wired to the right
 * conditions; that the generated SQL is right is for a test against a real database.
 */
public final class SpecificationProbe {

    private SpecificationProbe() {
    }

    /** A criteria builder whose every call returns a mock; keep it to verify what the specification asked for. */
    public static CriteriaBuilder criteriaBuilder() {
        return mock(CriteriaBuilder.class, RETURNS_MOCKS);
    }

    /** The conditions the specification combined with {@code and(...)} when run against the given builder. */
    @SuppressWarnings("unchecked")
    public static <T> Predicate[] conditionsOf(Specification<T> specification, CriteriaBuilder cb) {
        Root<T> root = mock(Root.class, RETURNS_MOCKS);
        specification.toPredicate(root, mock(CriteriaQuery.class, RETURNS_MOCKS), cb);
        ArgumentCaptor<Predicate[]> conditions = ArgumentCaptor.forClass(Predicate[].class);
        verify(cb).and(conditions.capture());
        return conditions.getValue();
    }
}
