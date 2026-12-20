package com.neusoft.cloudclinic.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.neusoft.cloudclinic.common.api.PageRequest;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

/** DEF-012: catalog pagination must clamp oversized page sizes and keep the lower bound. */
class PageSupportSizeBoundTest {

    @Test
    void clampsPageSizeToMaximumAndMinimum() {
        PageRequest oversized = new PageRequest();
        oversized.setSize(1_000_000);
        Pageable bounded = PageSupport.toPageable(oversized);

        assertThat(PageSupport.MAX_PAGE_SIZE).isEqualTo(200);
        assertThat(bounded.getPageSize()).isEqualTo(200);

        PageRequest zero = new PageRequest();
        zero.setSize(0);
        assertThat(PageSupport.toPageable(zero).getPageSize()).isEqualTo(1);

        PageRequest negative = new PageRequest();
        negative.setSize(-5);
        assertThat(PageSupport.toPageable(negative).getPageSize()).isEqualTo(1);

        PageRequest normal = new PageRequest();
        normal.setSize(20);
        assertThat(PageSupport.toPageable(normal).getPageSize()).isEqualTo(20);
    }
}
