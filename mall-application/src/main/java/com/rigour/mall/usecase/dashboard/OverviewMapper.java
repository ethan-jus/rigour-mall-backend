package com.rigour.mall.usecase.dashboard;

import com.rigour.mall.usecase.dashboard.Overview.*;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 01 专用跨域只读投影。不从各业务列表分页拼接统计，不修改原单。 */
@Mapper
interface OverviewMapper {
    Orders orders(@Param("start") Instant start, @Param("end") Instant end);
    Receipts receipts();
    long clubs();
    long orderingClubs();
    long users();
    long products();
    long published();
    Suppliers suppliers();
    long completedReturns();
    Policy policy();
    Shipments shipments(@Param("units") Set<Long> units);
    List<Warehouse> warehouses(@Param("units") Set<Long> units);
    List<Stock> inventory(@Param("units") Set<Long> units);
    List<Pending> pending(@Param("units") Set<Long> units, @Param("warehouse") Long warehouse,
                          @Param("line") Long line, @Param("orders") boolean orders);
    Goods goods(@Param("line") long line, @Param("orders") boolean orders, @Param("cost") boolean cost);
    List<String> images(@Param("sku") String sku);
    List<Receipt> payments(@Param("order") String order);
    List<Invoice> invoices(@Param("order") String order);
    List<Movement> movements(@Param("warehouse") long warehouse, @Param("line") long line);
    List<Delivery> deliveries(@Param("line") long line, @Param("delivery") boolean delivery,
                              @Param("acceptance") boolean acceptance);
    List<AfterSale> afterSales(@Param("line") long line);
}
