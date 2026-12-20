package com.neusoft.cloudclinic.catalog.application;

import com.neusoft.cloudclinic.common.api.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

final class PageSupport {

    static final int MAX_PAGE_SIZE = 200;

    private PageSupport() {
    }

    static Pageable toPageable(PageRequest request) {
        int page = request == null ? 1 : Math.max(request.getPage(), 1);
        int size = request == null ? 20 : Math.min(Math.max(request.getSize(), 1), MAX_PAGE_SIZE);
        String sortBy = request == null ? null : request.getSortBy();
        String direction = request == null ? "ASC" : request.getSortDirection();
        if (sortBy == null || sortBy.isBlank()) {
            return org.springframework.data.domain.PageRequest.of(page - 1, size);
        }
        Sort sort = "DESC".equalsIgnoreCase(direction)
                ? Sort.by(sortBy).descending()
                : Sort.by(sortBy).ascending();
        return org.springframework.data.domain.PageRequest.of(page - 1, size, sort);
    }
}
