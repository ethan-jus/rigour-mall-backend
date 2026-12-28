package com.rigour.mall.usecase.dashboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 01 综合看板。无权限的数字留空，有权限而无记录时返回零。 */
public record Overview(Instant syncedAt, Orders orders, Receipts receipts, Long clubs, Long orderingClubs,
                       Long users, Long products, Long published, Suppliers suppliers, Long completedReturns,
                       Policy policy, Shipments shipments, List<Group> groups, List<Stock> inventory) {
    public record Orders(long total, long newThisMonth, BigDecimal payable) {}
    public record Receipts(BigDecimal received, BigDecimal outstanding, String terms) {}
    public record Suppliers(long total, long cooperating) {}
    public record Policy(Integer hours, String categories) {}
    public record Shipments(long shipped, long signed) {}
    public record Warehouse(String id, String unitId, String name, String type, boolean enabled) {}
    public record Group(Warehouse warehouse, List<Pending> rows) {}
    public record Stock(String code, String name, long quantity) {}
    public record Pending(String id, String warehouseId, String taskNo, String orderNo, String itemKind,
                          String code, String skuCode, String name, String category, String unit, Integer boxQty,
                          int quantity, String imageKey, String receiver, String phone, String club) {}

    public record Goods(String spec, String description, BigDecimal cost, BigDecimal price, String supplier,
                        String buyer, String buyerPhone, String address, String payMode, Boolean paid,
                        BigDecimal goodsAmount, BigDecimal payable, String saleUnit, Integer saleQuantity,
                        boolean verified) {}
    public record Receipt(String number, BigDecimal amount, BigDecimal received, String status) {}
    public record Invoice(String number, String title, BigDecimal amount, String status, String invoiceNo) {}
    public record Movement(String type, Instant time, String number, int quantity, String operator, String lot,
                           Instant inboundAt, String sourceType, String plan, String delivery,
                           String sourceLot, String transfer) {}
    public record AfterSale(String number, String type, int quantity, String status) {}
    public record Delivery(String shipmentNo, String mode, String carrier, String tracking, Instant shippedAt, Instant acceptedAt,
                           String state, Instant syncedAt, String deliveryPhotos, String acceptancePhotos) {}
    public record Detail(Warehouse warehouse, Pending row, Goods goods, List<String> images,
                         List<Receipt> receipts, List<Invoice> invoices, List<Movement> history,
                         List<AfterSale> afterSales, List<Delivery> deliveries) {}
}
