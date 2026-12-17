package com.rigour.mall.usecase.trade;

import com.rigour.mall.supply.api.OrderFulfillment.LineProgress;
import com.rigour.mall.supply.api.OrderFulfillment.Progress;
import com.rigour.mall.supply.api.OrderFulfillment.Stage;
import com.rigour.mall.supply.api.StockPlans.UrgentPlanLink;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.trade.view.OrderFulfillmentView;
import com.rigour.mall.usecase.trade.view.OrderFulfillmentView.OrderFulfillmentLine;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 单次后台详情请求内，将仓库进度与已授权订单的成交行核对，校验通过后才能对外展示。 */
final class OrderFulfillmentSnapshot {
    /** 实购和赠品的主键来自不同表，不能仅按行号或 SKU 合并。 */
    private record LineKey(String itemKind, long lineId) {}
    private record Row(OrderReadLine source, LineProgress progress) {}

    private static final int LOG_LIMIT = 8;
    private static final Pattern LOG_CODE = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private final Stage stage;
    private final List<Row> rows;

    private OrderFulfillmentSnapshot(Stage stage, List<Row> rows) {
        this.stage = stage;
        this.rows = rows;
    }

    /** 首次接单仅接受按下单默认仓分配的未出库整单，缺货为正常接单结果。 */
    static OrderFulfillmentSnapshot created(String orderNo, long orderId, List<OrderReadLine> lines, Progress result) {
        var snapshot = match(orderNo, orderId, lines, result);
        if (snapshot == null || (snapshot.stage != Stage.WAITING_STOCK && snapshot.stage != Stage.READY_TO_SHIP)) {
            return null;
        }
        return snapshot.rows.stream().allMatch(row -> row.progress().warehouseCode().equals(row.source().defaultWarehouseCode()))
                ? snapshot : null;
    }

    static OrderFulfillmentSnapshot match(String orderNo, long orderId, List<OrderReadLine> lines, Progress result) {
        if (result == null || !orderNo.equals(result.orderNo()) || result.stage() == null || result.lines() == null) {
            return null;
        }
        if (result.stage() == Stage.NOT_STARTED || result.stage() == Stage.CANCELLED) {
            return result.lines().isEmpty() ? new OrderFulfillmentSnapshot(result.stage(), List.of()) : null;
        }
        if (lines.isEmpty() || result.lines().size() != lines.size()) {
            return null;
        }
        var byLine = new HashMap<LineKey, LineProgress>();
        var taskWarehouses = new HashMap<String, String>();
        for (var detail : result.lines()) {
            if (detail == null || (!"SALE".equals(detail.itemKind()) && !"GIFT".equals(detail.itemKind()))
                    || detail.taskNo() == null || detail.taskNo().isBlank()
                    || detail.warehouseCode() == null || detail.warehouseCode().isBlank()
                    || detail.quantity() <= 0 || detail.reservedQty() < 0 || detail.shortageQty() < 0 || detail.shippedQty() < 0
                    || (long) detail.reservedQty() + detail.shortageQty() + detail.shippedQty() != detail.quantity()
                    || byLine.put(new LineKey(detail.itemKind(), detail.lineId()), detail) != null) {
                return null;
            }
            // 任务号在仓储侧唯一。同仓可有多行，同一任务不能指向两个发货仓。
            String task = detail.taskNo().strip().toUpperCase(Locale.ROOT);
            String warehouse = taskWarehouses.putIfAbsent(task, detail.warehouseCode());
            if (warehouse != null && !warehouse.equals(detail.warehouseCode())) return null;
        }
        boolean shipped = false;
        boolean pending = false;
        boolean shortage = false;
        var rows = new ArrayList<Row>(lines.size());
        for (var source : lines) {
            var detail = byLine.remove(new LineKey(source.itemKind(), source.id()));
            if (source.orderId() != orderId || detail == null || source.quantity() != detail.quantity()
                    || source.shippedQty() != detail.shippedQty()) {
                return null;
            }
            rows.add(new Row(source, detail));
            shipped |= detail.shippedQty() > 0;
            pending |= detail.shippedQty() < detail.quantity();
            shortage |= detail.shortageQty() > 0;
        }
        // 已出库一部分时优先显示部分出库，仍缺货的行继续展示缺口。
        Stage expected = shipped ? (pending ? Stage.PARTIAL_SHIPPED : Stage.SHIPPED)
                : (shortage ? Stage.WAITING_STOCK : Stage.READY_TO_SHIP);
        return expected == result.stage() ? new OrderFulfillmentSnapshot(result.stage(), rows) : null;
    }

    /** 仅汇总通过整单校验的回包。数量覆盖整单，最多展示八行，不记录客户、地址或原始报文。 */
    String logSummary() {
        long reserved = 0, shortage = 0, shipped = 0;
        var sample = new StringJoiner("；", "[", "]");
        for (int i = 0; i < rows.size(); i++) {
            var line = rows.get(i).progress();
            reserved += line.reservedQty();
            shortage += line.shortageQty();
            shipped += line.shippedQty();
            if (i < LOG_LIMIT) {
                sample.add("来源行=" + line.itemKind() + "/" + line.lineId()
                        + " 任务=" + logCode(line.taskNo()) + " 仓=" + logCode(line.warehouseCode())
                        + " 预占=" + line.reservedQty() + " 缺货=" + line.shortageQty() + " 实发=" + line.shippedQty()
                        + " 加急备货号=" + logCode(line.urgentPlanNo()));
            }
        }
        return "明细数=" + rows.size() + " 预占=" + reserved + " 缺货=" + shortage + " 实发=" + shipped
                + " 明细=" + sample + " 省略行数=" + Math.max(0, rows.size() - LOG_LIMIT);
    }

    static String logCode(String value) {
        if (value == null || value.isBlank()) return "-";
        return LOG_CODE.matcher(value).matches() ? value : "[已隐藏]";
    }

    Stream<String> warehouseCodes() {
        return rows.stream().map(row -> row.progress().warehouseCode());
    }

    boolean hasUrgentPlans() {
        return rows.stream().anyMatch(row -> row.progress().urgentPlanNo() != null);
    }

    OrderFulfillmentView view(Map<String, String> warehouses, OrderDetailLabels display,
                              boolean canViewPlans, List<UrgentPlanLink> links) {
        var byLine = new HashMap<LineKey, UrgentPlanLink>();
        for (var link : links) {
            byLine.put(new LineKey(link.itemKind(), link.lineId()), link);
        }
        var details = rows.stream().map(row -> {
            var line = row.progress();
            String planNo = canViewPlans ? line.urgentPlanNo() : null;
            var link = byLine.get(new LineKey(line.itemKind(), line.lineId()));
            if (link != null && (planNo == null || !planNo.equals(link.planNo()))) {
                link = null;
            }
            String planView = link == null ? null : link.stockPlan() ? "stock-plans" : "arrivals";
            return new OrderFulfillmentLine(line.itemKind(), Long.toString(line.lineId()), row.source().productName(),
                    row.source().skuCode(), line.taskNo(), line.warehouseCode(), warehouses.get(line.warehouseCode()),
                    line.quantity(), line.reservedQty(), line.shortageQty(), line.shippedQty(),
                    planNo, link == null ? null : link.planId(), planView);
        }).toList();
        return new OrderFulfillmentView(stage.name(), display.label(SystemDictionaries.FULFILLMENT_STAGE, stage.name()), details);
    }
}
