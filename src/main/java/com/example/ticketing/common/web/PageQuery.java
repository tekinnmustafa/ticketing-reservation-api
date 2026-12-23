package com.example.ticketing.common.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * The {@code page} and {@code size} query parameters. Both are limited, so one request cannot load a whole table.
 * Sorting is not configurable: accepting property names from clients would expose the internal model.
 */
public record PageQuery(
        @Min(0) @Max(10_000) Integer page,
        @Min(1) @Max(100) Integer size) {

    private static final int DEFAULT_SIZE = 20;

    public PageQuery {
        page = Objects.requireNonNullElse(page, 0);
        size = Objects.requireNonNullElse(size, DEFAULT_SIZE);
    }

    public Pageable toPageable(Sort sort) {
        return PageRequest.of(page, size, sort);
    }
}
