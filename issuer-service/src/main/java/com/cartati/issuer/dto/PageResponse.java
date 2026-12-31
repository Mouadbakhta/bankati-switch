package com.cartati.issuer.dto;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/** Page JSON stable (même forme que NotificationPage du contrat), au lieu de la sérialisation interne de Spring. */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> mapper) {
        return new PageResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(),
                page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
