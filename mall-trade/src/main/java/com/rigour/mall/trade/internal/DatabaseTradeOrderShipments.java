package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.trade.internal.model.ShipmentStatusEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 客户配送实发回写。交易更新与仓储扣减必须共用调用方的出库事务。 */
@Service
class DatabaseTradeOrderShipments implements TradeOrderShipments {
    private static final System.Logger LOG = System.getLogger(DatabaseTradeOrderShipments.class.getName());
    private static final Pattern NUMBER = Pattern.compile("[A-Za-z0-9._-]{1,32}");
    private static final Instant FIRST_TIME = Instant.parse("1000-01-01T00:00:00Z");
    private static final Instant END_TIME = Instant.parse("+10000-01-01T00:00:00Z");
    private static final Comparator<ShippedLine> SOURCE =
            Comparator.comparing(ShippedLine::itemKind).thenComparingLong(ShippedLine::lineId);

    private final TradeOrderShipmentMapper mapper;
    private final IdGenerator ids;
    private final OriginLookup origins;

    DatabaseTradeOrderShipments(TradeOrderShipmentMapper mapper, IdGenerator ids, OriginLookup origins) {
        this.mapper = mapper;
        this.ids = ids;
        this.origins = origins;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordShipment(Shipment input) {
        long start = System.nanoTime();
        try {
            Shipment shipment = normalize(input);
            DeliveryTransactionLog.observe(LOG, "recordShipment", shipment.orderNo(), shipment.shipmentNo(), start);
            LOG.log(System.Logger.Level.INFO, "recordShipment 接收订单出库，订单={0} 批次={1} 员工={2} 时间={3} 明细行数={4} 本批件数={5}",
                    shipment.orderNo(), shipment.shipmentNo(), Long.toString(shipment.actorId()),
                    shipment.shippedAt(), shipment.lines().size(),
                    shipment.lines().stream().mapToLong(ShippedLine::shippedQty).sum());
            LOG.log(System.Logger.Level.INFO, "recordShipment 订单={0} 批次={1} 实发来源行={2}",
                    shipment.orderNo(), shipment.shipmentNo(), shipment.lines().stream()
                            .map(line -> line.itemKind() + "#" + line.lineId() + " 实发=" + line.shippedQty()).toList());
            String result = apply(shipment);
            LOG.log(System.Logger.Level.INFO, "recordShipment 订单出库回写，订单={0} 批次={1} 结果={2} 耗时毫秒={3}",
                    shipment.orderNo(), shipment.shipmentNo(), result, (System.nanoTime() - start) / 1_000_000);
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING, "recordShipment 订单出库回写失败，订单={0} 批次={1} 原因={2} 耗时毫秒={3}",
                    input != null && validNo(input.orderNo()) ? input.orderNo() : "-",
                    input != null && validNo(input.shipmentNo()) ? input.shipmentNo() : "-",
                    ex instanceof BizException biz ? biz.errorCode().name() + " " + biz.getMessage() : ex.getClass().getSimpleName(),
                    (System.nanoTime() - start) / 1_000_000);
            throw ex;
        }
    }

    private String apply(Shipment shipment) {
        String previous = mapper.lockStatus(shipment.orderNo());
        if (previous == null) {
            throw BizException.stateConflict("配送批次对应订单不存在或已删除");
        }
        // 全局批次先防重，再判断当前状态。已全部发货、甚至已签收后的原批次重试也应成功。
        String hash = digest(shipment);
        mapper.reserve(ids.nextId(), shipment, hash);
        var receipt = mapper.reservation(shipment.shipmentNo());
        if (receipt == null) {
            throw new IllegalStateException("配送批次登记失败");
        }
        if (!hash.equals(receipt.requestHash())) {
            throw new BizException(ErrorCode.IDEMPOTENCY_KEY_REUSED, "配送批次已使用，请核对原订单、时间、员工与明细");
        }
        // 历史已完成批次未留仓库、任务快照，只允许原请求摘要完全一致的无副作用重放。
        if (receipt.completed() && receipt.taskNo() == null && receipt.warehouseCode() == null) {
            return "历史原批次重放，未重复累计";
        }
        if (!receipt.completed() && !"TO_SHIP".equals(previous) && !"PARTIAL_SHIPPED".equals(previous)) {
            throw BizException.stateConflict("当前订单状态不允许出库");
        }
        // 先等仓库确认接单，避免提前推进到部分出库后，调度任务再也扫不到这笔待推请求。
        if (!receipt.completed() && mapper.pendingFulfillmentId(shipment.orderNo()) != null) {
            throw BizException.stateConflict("仓储尚未确认接单，请待接单完成后重试出库");
        }
        var origin = origins.lock(shipment, receipt.completed());
        if (origin == null || origin.taskNo() == null || origin.taskNo().isBlank()
                || origin.warehouseCode() == null || origin.warehouseCode().isBlank()) {
            throw BizException.stateConflict("缺少有效的客户配送单，或配送单与履约任务的订单、发货仓不一致");
        }
        LOG.log(System.Logger.Level.INFO, "recordShipment 核对配送归属，订单={0} 批次={1} 任务={2} 实际仓={3}",
                shipment.orderNo(), shipment.shipmentNo(), origin.taskNo(), origin.warehouseCode());
        if (receipt.completed()) {
            if (!origin.taskNo().equals(receipt.taskNo()) || !origin.warehouseCode().equals(receipt.warehouseCode())) {
                throw new BizException(ErrorCode.IDEMPOTENCY_KEY_REUSED, "配送批次对应的任务或发货仓与首次回执不同");
            }
            return "原批次重放，未重复累计";
        }

        var sales = shipment.lines().stream().filter(l -> "SALE".equals(l.itemKind())).toList();
        var gifts = shipment.lines().stream().filter(l -> "GIFT".equals(l.itemKind())).toList();
        if (!sales.isEmpty() && mapper.shipItems(shipment, sales) != sales.size()) {
            throw BizException.stateConflict("实购行不属于当前订单、已删除或超过可发数量");
        }
        if (!gifts.isEmpty() && mapper.shipGifts(shipment, gifts) != gifts.size()) {
            throw BizException.stateConflict("赠品行不属于当前订单、已删除或超过可发数量");
        }
        if (mapper.advance(shipment, previous) != 1) {
            throw BizException.versionConflict("订单状态已变化，请刷新后核对出库结果");
        }
        String next = mapper.lockStatus(shipment.orderNo());
        LocalDateTime utc = LocalDateTime.ofInstant(shipment.shippedAt(), ZoneOffset.UTC);
        long quantity = shipment.lines().stream().mapToLong(ShippedLine::shippedQty).sum();
        var event = new ShipmentStatusEvent(ids.nextId(), shipment.orderNo(), previous, next, "STAFF",
                shipment.actorId(), "客户配送批次 " + shipment.shipmentNo() + " 实发 " + quantity + " 件",
                utc, shipment.actorId());
        if (mapper.insert(event) != 1 || mapper.complete(shipment, utc, origin) != 1) {
            throw new IllegalStateException("配送批次日志或回执保存失败");
        }
        return previous + " → " + next + "，实发 " + quantity + " 件";
    }

    private static boolean validNo(String value) {
        return value != null && NUMBER.matcher(value).matches();
    }

    static Shipment normalize(Shipment input) {
        if (input == null || !validNo(input.orderNo()) || !validNo(input.shipmentNo()) || input.actorId() <= 0
                || input.shippedAt() == null || input.shippedAt().isBefore(FIRST_TIME)
                || !input.shippedAt().isBefore(END_TIME) || input.lines() == null || input.lines().isEmpty()) {
            throw BizException.badRequest("订单号、配送批次号、出库员工、出库时间和实发明细必须有效");
        }
        var lines = new ArrayList<>(input.lines());
        for (var line : lines) {
            if (line == null || !("SALE".equals(line.itemKind()) || "GIFT".equals(line.itemKind()))
                    || line.lineId() <= 0 || line.shippedQty() <= 0) {
                throw BizException.badRequest("出库明细须为有效的实购或赠品行，实发数量必须为正数");
            }
        }
        lines.sort(SOURCE);
        for (int i = 1; i < lines.size(); i++) {
            if (SOURCE.compare(lines.get(i - 1), lines.get(i)) == 0) {
                throw BizException.badRequest("同批配送的相同来源行请先汇总实发数量");
            }
        }
        return new Shipment(input.orderNo(), input.shipmentNo(), input.shippedAt().truncatedTo(ChronoUnit.MICROS),
                input.actorId(), List.copyOf(lines));
    }

    private static String digest(Shipment shipment) {
        StringBuilder content = new StringBuilder(shipment.orderNo()).append('|').append(shipment.shipmentNo())
                .append('|').append(shipment.actorId()).append('|').append(shipment.shippedAt());
        for (var line : shipment.lines()) {
            content.append('|').append(line.itemKind()).append(':').append(line.lineId()).append(':').append(line.shippedQty());
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("无法计算配送批次摘要", ex);
        }
    }
}
