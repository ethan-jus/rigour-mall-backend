package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.usecase.finance.returns.AfterSaleSettlement;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

@Schema(description = "整单进度与当前入口有权查看的明细，版本用于提交，仓库完成不代表结案")
public record AfterSaleView(String afterSaleNo, String orderNo, String type, String source, String status,
                            String reason, String description, String customer, long version, Instant createdAt,
                            List<String> allowedActions, List<Line> items, List<Entry> history,
                            AfterSaleSettlement.Result settlement) {
    @Schema(name = "AfterSaleGoods", description = "实签批次和基础件数。商品信息来自成交快照")
    public record Goods(
            @JsonSerialize(using = ToStringSerializer.class) @Schema(type = "string") long receiptId,
            @JsonSerialize(using = ToStringSerializer.class) @Schema(type = "string") long sourceId,
            String acceptanceNo, Instant acceptedAt, String shipmentNo,
            @JsonSerialize(using = ToStringSerializer.class) @Schema(type = "string") long shipmentItemId,
            String warehouseName, String itemKind, String skuCode, String productName, String spec,
            int signedQty, int available) {}

    @Schema(name = "AfterSaleOptions")
    public record Options(String orderNo, String customer, List<Goods> items) {}

    @Schema(name = "AfterSaleLine", description = "WAITING 待办，DIFFERENCE 有差异，WAIT_STOCK 待补货，RESEND 已预占，SENT 待签收，DONE 已办，UNKNOWN 需核实")
    public record Line(
            @JsonSerialize(using = ToStringSerializer.class) @Schema(type = "string") long itemId,
            Goods goods, String skuCode, int applied, int approved, int received, String progress,
            List<String> allowedActions, Boolean stockReceived) {}

    @Schema(name = "AfterSaleEntry")
    public record Entry(String stage,
            @JsonSerialize(using = ToStringSerializer.class) @Schema(type = "string") Long itemId,
            String operator, Instant time, String remark, Integer quantity, String quality,
            String mode, String carrier, String trackingNo, List<String> photos) {}

    @Schema(name = "AfterSaleStock")
    public record Stock(String type, String source, String status, String progress, String reason,
                        String productName, String spec, int applied, int received, List<String> allowedActions) {}

    public record Activity(String no, long itemId, String orderNo, String skuCode, String kind, Instant createdAt,
                           String trackingNo, boolean done, int quantity, Stock detail) {}
}
