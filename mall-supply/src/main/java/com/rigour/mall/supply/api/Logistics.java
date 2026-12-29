package com.rigour.mall.supply.api;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/** 只允许通过已授权的业务单据读取轨迹。 */
public interface Logistics {
    enum Kind { CUSTOMER, TRANSFER, PURCHASE, RETURN_SHIP, EXCHANGE_SHIP }

    record Parcel(Kind kind, String no, long itemId) {}

    record Node(String time, String context) {}

    record Trace(String subscription, String state, Instant syncedAt, Instant signedAt,
                 List<Node> nodes, String message, boolean canCorrectPhone) {
        public Trace(String subscription, String state, Instant syncedAt, Instant signedAt,
                     List<Node> nodes, String message) {
            this(subscription, state, syncedAt, signedAt, nodes, message, false);
        }
    }

    void register(Parcel parcel, String owner, String carrier, String number, String phone);

    boolean visibleAtWarehouse(Parcel parcel, Set<Long> units);

    Trace trace(Parcel parcel);

    Trace refresh(Parcel parcel);

    Trace correctPhone(Parcel parcel, String phoneTail);

    record Shipment(String orderNo, String status, LocalDateTime shippedAt) {}

    Shipment shipment(String no);

    boolean callback(long id, String param, String sign);
}
