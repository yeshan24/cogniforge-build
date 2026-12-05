package com.cogniforge.common;

import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * limit/offset paging for list endpoints: ?limit=1..500&offset=0.. . Without limit a list returns
 * at most MAX_LIMIT rows, so no endpoint returns an unbounded result. A page shorter than the
 * limit is the last one.
 */
public record Paging(int limit, int offset) {

    public static final int MAX_LIMIT = 500;

    public static Paging of(Integer limit, Integer offset) {
        int l = limit == null ? MAX_LIMIT : limit;
        int o = offset == null ? 0 : offset;
        if (l < 1 || l > MAX_LIMIT) {
            throw new ResponseStatusException(BAD_REQUEST, "limit must be between 1 and " + MAX_LIMIT);
        }
        if (o < 0) {
            throw new ResponseStatusException(BAD_REQUEST, "offset must not be negative");
        }
        return new Paging(l, o);
    }

    /** SQL to append after ORDER BY; bind with {@link #args(Object...)}. */
    public static final String SQL = " limit ? offset ?";

    /** The given query arguments followed by limit and offset. */
    public Object[] args(Object... before) {
        List<Object> all = new ArrayList<>(List.of(before));
        all.add(limit);
        all.add(offset);
        return all.toArray();
    }
}
