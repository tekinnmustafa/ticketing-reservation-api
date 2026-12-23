package com.example.ticketing.event;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.jpa.domain.Specification;

/**
 * Building blocks for event queries. A filter without a value adds no condition at all. The usual alternative,
 * {@code (:from is null or e.startsAt >= :from)}, fails on PostgreSQL, which cannot infer the type of a null parameter.
 */
final class EventSpecifications {

    private static final char ESCAPE = '\\';

    private EventSpecifications() {}

    static Specification<Event> isPublished() {
        return (event, query, builder) -> builder.isTrue(event.get("published"));
    }

    static Specification<Event> ownedBy(UUID ownerId) {
        return ownerId == null
                ? Specification.unrestricted()
                : (event, query, builder) -> builder.equal(event.get("ownerId"), ownerId);
    }

    static Specification<Event> startsAtOrAfter(Instant from) {
        return from == null
                ? Specification.unrestricted()
                : (event, query, builder) -> builder.greaterThanOrEqualTo(event.get("startsAt"), from);
    }

    static Specification<Event> startsAtOrBefore(Instant to) {
        return to == null
                ? Specification.unrestricted()
                : (event, query, builder) -> builder.lessThanOrEqualTo(event.get("startsAt"), to);
    }

    static Specification<Event> titleOrVenueContains(String text) {
        if (text == null || text.isBlank()) {
            return Specification.unrestricted();
        }
        String pattern = "%" + escapeWildcards(text.strip()) + "%";
        return (event, query, builder) -> builder.or(
                containsIgnoringCase(builder, event.get("title"), pattern),
                containsIgnoringCase(builder, event.get("venue"), pattern));
    }

    /**
     * Uses {@code ilike} instead of comparing {@code lower(...)} values: lower-casing depends on the language of the
     * server, and in Turkish "INDIE" becomes "ındıe", which would no longer match "indie".
     */
    private static Predicate containsIgnoringCase(
            CriteriaBuilder builder, Expression<String> column, String pattern) {
        return ((HibernateCriteriaBuilder) builder).ilike(column, pattern, ESCAPE);
    }

    /** Makes {@code %} and {@code _} ordinary characters, so searching for "100%" does not match everything. */
    private static String escapeWildcards(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
