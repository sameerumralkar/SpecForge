package com.acme.customer.common;

import java.util.List;

/** A page of results. */
public class PageResponse<T> {
    private List<T> items;
    private long totalCount;
    private T first;
}
