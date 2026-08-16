package com.orderflow.common.event;

public final class Topics {

    public static final String ORDER_CREATED = "orderflow.order.created";
    public static final String STOCK_RESERVED = "orderflow.stock.reserved";
    public static final String STOCK_REJECTED = "orderflow.stock.rejected";

    private Topics() {
    }
}
