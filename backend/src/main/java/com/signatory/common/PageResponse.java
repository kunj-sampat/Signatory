package com.signatory.common;

import org.springframework.data.domain.Page;

import java.util.List;

public record PageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious,
        String nextCursor
) {
    public static <T> PageResponse<T> from(Page<T> pageData) {
        return new PageResponse<>(
                pageData.getContent(),
                pageData.getNumber(),
                pageData.getSize(),
                pageData.getTotalElements(),
                pageData.getTotalPages(),
                pageData.hasNext(),
                pageData.hasPrevious(),
                null
        );
    }

    public static <T> PageResponse<T> cursor(
            List<T> items,
            int page,
            int size,
            long totalElements,
            boolean hasNext,
            boolean hasPrevious,
            String nextCursor
    ) {
        int totalPages = size > 0 ? (int) Math.ceil((double) totalElements / size) : 0;
        return new PageResponse<>(
                items,
                page,
                size,
                totalElements,
                totalPages,
                hasNext,
                hasPrevious,
                nextCursor
        );
    }
}
