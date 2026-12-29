package com.rigour.mall.supply.internal;

import com.rigour.mall.supply.api.Logistics.Parcel;
import com.rigour.mall.supply.api.Logistics.Shipment;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;

@Mapper
interface TrackingMapper {
    record Bill(long id, String carrierCode, String trackingNo, String phoneTail, String subscription,
                int attempts, LocalDateTime syncedAt, String latestState, LocalDateTime latestAt,
                LocalDateTime signedAt, String nodesJson, String lastError, long version) {}

    Shipment shipment(String no);

    int claimCorrection(Bill bill);

    int requirePhone(long id, long version, String error);

    String phone(long warehouse);

    void insert(long id, String owner, String code, String number, String tail, String error);

    void link(long id, Parcel parcel, String owner, String code, String number);

    boolean visible(Parcel parcel, Set<Long> units);

    Bill find(Parcel parcel);

    Bill get(long id);

    List<Bill> due();

    int claim(Bill bill, boolean manual);

    int abort(long id, long version);

    int retry(long id, long version, String error);

    int subscribed(long id, long version);

    int update(long id, long version, String state, LocalDateTime latest, LocalDateTime signed,
               String nodes, String subscription, boolean terminal, String phoneTail);

    List<Long> shipments(long id);

    void projectLinked(long id, String shipmentNo);

    void project(long id, long shipment, long waybill);
}
