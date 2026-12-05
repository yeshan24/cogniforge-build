package com.cogniforge.common;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** A Spring Data Pageable for any limit and offset (PageRequest only allows whole pages). */
public record OffsetPage(Paging paging, Sort sort) implements Pageable {

    @Override public int getPageNumber() { return paging.offset() / paging.limit(); }
    @Override public int getPageSize() { return paging.limit(); }
    @Override public long getOffset() { return paging.offset(); }
    @Override public Sort getSort() { return sort; }

    @Override
    public Pageable next() {
        return new OffsetPage(new Paging(paging.limit(), paging.offset() + paging.limit()), sort);
    }

    @Override
    public Pageable previousOrFirst() {
        return hasPrevious() ? new OffsetPage(new Paging(paging.limit(), Math.max(0, paging.offset() - paging.limit())), sort) : first();
    }

    @Override
    public Pageable first() {
        return new OffsetPage(new Paging(paging.limit(), 0), sort);
    }

    @Override
    public Pageable withPage(int pageNumber) {
        return new OffsetPage(new Paging(paging.limit(), pageNumber * paging.limit()), sort);
    }

    @Override public boolean hasPrevious() { return paging.offset() > 0; }
}
