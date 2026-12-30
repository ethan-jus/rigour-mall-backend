package com.rigour.mall.trade.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.internal.TradeOrderAcceptanceMapper.ReceiptRow;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 每个已出库批次一次最终签收。重放只核对历史事实，不能通过重试修改签收或消除异常。 */
@Service
class DatabaseTradeOrderAcceptances implements TradeOrderAcceptances {
    private static final System.Logger LOG = System.getLogger(DatabaseTradeOrderAcceptances.class.getName());
    private static final Pattern NUMBER = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Comparator<AcceptedLine> SOURCE =
            Comparator.comparing(AcceptedLine::itemKind).thenComparingLong(AcceptedLine::lineId);
    private final TradeOrderShipmentMapper shipments;
    private final TradeOrderAcceptanceMapper db;
    private final TradeOrderReads orders;
    private final BuyerVerification buyers;
    private final IdGenerator ids;

    DatabaseTradeOrderAcceptances(TradeOrderShipmentMapper shipments, TradeOrderAcceptanceMapper db,
                                  TradeOrderReads orders, BuyerVerification buyers, IdGenerator ids) {
        this.shipments = shipments;
        this.db = db;
        this.orders = orders;
        this.buyers = buyers;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean recordAcceptance(Acceptance input) {
        long start = System.nanoTime();
        try {
            var r = normalize(input);
            DeliveryTransactionLog.observe(LOG, "recordAcceptance", r.orderNo(), r.shipmentNo(), start);
            LOG.log(System.Logger.Level.INFO, "recordAcceptance 接收签收结果，订单={0} 批次={1} 回执={2} 方式={3} 行数={4} 凭证数={5} 时间={6}",
                    r.orderNo(), r.shipmentNo(), r.acceptanceNo(), r.acceptMode(), r.lines().size(), r.proofKeys().size(), r.acceptedAt());
            LOG.log(System.Logger.Level.DEBUG, "recordAcceptance 批次={0} 签收来源行={1}", r.shipmentNo(), r.lines());
            boolean inserted = apply(r);
            LOG.log(System.Logger.Level.INFO, "recordAcceptance 签收处理结束，订单={0} 批次={1} 回执={2} 新登记={3} 耗时毫秒={4}",
                    r.orderNo(), r.shipmentNo(), r.acceptanceNo(), inserted, (System.nanoTime() - start) / 1_000_000);
            return inserted;
        } catch (RuntimeException ex) {
            LOG.log(System.Logger.Level.WARNING, "recordAcceptance 签收回写失败，订单={0} 批次={1} 回执={2} 原因={3} 耗时毫秒={4}",
                    input != null && number(input.orderNo(), 32) ? input.orderNo() : "-",
                    input != null && number(input.shipmentNo(), 32) ? input.shipmentNo() : "-",
                    input != null && number(input.acceptanceNo(), 64) ? input.acceptanceNo() : "-",
                    ex instanceof BizException biz ? biz.errorCode() + " " + biz.getMessage() : ex.getClass().getSimpleName(),
                    (System.nanoTime() - start) / 1_000_000);
            throw ex;
        }
    }

    private boolean apply(Acceptance r) {
        String before = shipments.lockStatus(r.orderNo());
        if (before == null) throw TradeError.ACCEPTANCE_ORDER_MISSING.exception();
        var head = orders.find(r.orderNo());
        if (head == null) throw TradeError.ACCEPTANCE_ORDER_MISSING.exception();
        if (r.acceptMode() == Mode.BUYER_CONFIRM && !buyers.matches(r.confirmerId(), head.userNo())) {
            throw TradeError.ACCEPTANCE_BUYER_REQUIRED.exception();
        }
        var utc = LocalDateTime.ofInstant(r.acceptedAt(), ZoneOffset.UTC);
        var shipped = shipments.recordedAt(r.orderNo(), r.shipmentNo());
        if (shipped == null || utc.isBefore(shipped)) throw TradeError.ACCEPTANCE_BEFORE_SHIPMENT.exception();
        Boolean prior = db.existing(r, utc);
        if (prior != null) {
            if (!prior || !r.lines().equals(db.details(r.acceptanceNo()))) throw duplicate();
            LOG.log(System.Logger.Level.INFO, "签收已登记，忽略重复批次={0}", r.shipmentNo());
            return false;
        }
        if (!"PARTIAL_SHIPPED".equals(before) && !"SHIPPED".equals(before)) {
            throw TradeError.ACCEPTANCE_NOT_ALLOWED.exception();
        }
        var rows = reconcile(r);
        long id = ids.nextId();
        // 员工审计字段不写会员 ID，实际确认人另记在回执及订单事件上。
        Long employeeId = r.acceptMode() == Mode.STAFF_PROOF ? r.confirmerId() : null;
        try {
            if (db.register(id, r, utc, employeeId) != 1) throw TradeError.RECEIPT_REGISTRATION_FAILED.exception();
        } catch (DuplicateKeyException ex) {
            throw duplicate();
        }
        var sold = r.lines().stream().filter(l -> "SALE".equals(l.itemKind()) && l.acceptedQty() > 0).toList();
        if (db.insertLines(id, r.acceptanceNo(), employeeId, rows) != rows.size()
                || (!sold.isEmpty() && db.increment(r.orderNo(), employeeId, sold) != sold.size())) {
            throw TradeError.ACCEPTED_QUANTITY_MISMATCH.exception();
        }
        // 赠品实签按来源行汇总，不能将已配送数量当成签收量。
        var lines = orders.lines(head.id());
        record Source(String itemKind, long lineId) {}
        var sources = new HashSet<Source>();
        for (var line : lines) {
            if (line.acceptedQty() < 0 || line.acceptedQty() > line.shippedQty() || line.shippedQty() > line.quantity()) {
                throw TradeError.FULFILLMENT_QUANTITY_INVALID.exception();
            }
            sources.add(new Source(line.itemKind(), line.id()));
        }
        if (r.lines().stream().anyMatch(l -> !sources.contains(new Source(l.itemKind(), l.lineId())))) {
            throw TradeError.ACCEPTANCE_LINE_MISSING.exception();
        }
        long accepted = r.lines().stream().mapToLong(AcceptedLine::acceptedQty).sum();
        long rejected = r.lines().stream().mapToLong(AcceptedLine::rejectedQty).sum();
        long missing = rows.stream().mapToLong(ReceiptRow::shortQty).sum();
        boolean complete = "SHIPPED".equals(before) && rejected == 0 && missing == 0
                && lines.stream().allMatch(l -> l.acceptedQty() == l.quantity());
        String after = complete ? "COMPLETED" : before;
        String remark = "配送批次 " + r.shipmentNo() + " 实签 " + accepted + " 件，拒收 " + rejected + " 件，短收 " + missing
                + " 件" + (missing + rejected > 0 ? "，待异常处理" : "");
        if (db.advance(r.orderNo(), employeeId, before, after) != 1
                || db.log(ids.nextId(), r, before, after, remark, utc, employeeId) != 1) {
            throw TradeError.ACCEPTANCE_STALE.exception();
        }
        LOG.log(missing + rejected > 0 ? System.Logger.Level.WARNING : System.Logger.Level.INFO,
                "recordAcceptance 订单签收回写，订单={0} 批次={1} 回执={2} 结果={3} 状态={4} 签收来源行={5}",
                r.orderNo(), r.shipmentNo(), r.acceptanceNo(), remark, after, rows.stream().map(row ->
                        row.line().itemKind() + "#" + row.line().lineId() + " 实签=" + row.line().acceptedQty()
                                + " 拒收=" + row.line().rejectedQty() + " 短收=" + row.shortQty()).toList());
        return true;
    }

    private List<ReceiptRow> reconcile(Acceptance r) {
        var dispatched = shipments.recordedLines(r.orderNo(), r.shipmentNo());
        if (dispatched.size() != r.lines().size()) throw TradeError.ACCEPTANCE_LINES_INCOMPLETE.exception();
        var rows = new ArrayList<ReceiptRow>();
        for (int i = 0; i < dispatched.size(); i++) {
            var source = dispatched.get(i);
            var line = r.lines().get(i);
            // 员工必须核清本批全部件数。仓配历史明细与交易快照的差额不能自动登记为短收。
            long counted = (long) line.acceptedQty() + line.rejectedQty();
            if (!source.itemKind().equals(line.itemKind()) || source.lineId() != line.lineId()
                    || counted > source.shippedQty()
                    || (r.acceptMode() == Mode.STAFF_PROOF && counted != source.shippedQty())) {
                throw TradeError.ACCEPTANCE_LINE_MISMATCH.exception();
            }
            rows.add(new ReceiptRow(ids.nextId(), line, source.shippedQty() - line.acceptedQty() - line.rejectedQty()));
        }
        return rows;
    }

    private BizException duplicate() {
        return TradeError.RECEIPT_REUSED.exception();
    }

    static Acceptance normalize(Acceptance r) {
        if (r == null || !number(r.orderNo(), 32) || !number(r.shipmentNo(), 32) || !number(r.acceptanceNo(), 64)
                || r.acceptedAt() == null || r.acceptedAt().isAfter(Instant.now()) || r.acceptedAt().isBefore(Instant.EPOCH)
                || r.acceptMode() == null || r.lines() == null || r.lines().isEmpty()) {
            throw TradeError.ACCEPTANCE_REQUEST_INVALID.exception();
        }
        if (r.acceptMode() == Mode.LOGISTICS ? r.confirmerId() != null : r.confirmerId() == null || r.confirmerId() <= 0) {
            throw TradeError.ACCEPTANCE_ACTOR_INVALID.exception();
        }
        List<String> proofs = r.proofKeys() == null ? List.of() : new ArrayList<>(r.proofKeys());
        if ((r.acceptMode() == Mode.STAFF_PROOF && proofs.isEmpty()) || proofs.stream().anyMatch(k ->
                k == null || k.isBlank() || !k.equals(k.strip()) || k.startsWith("/") || k.contains("..")
                || k.contains("\\") || k.contains("?") || k.contains("#") || k.contains(":")
                || k.chars().anyMatch(Character::isISOControl) || k.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 1024)
                || new HashSet<>(proofs).size() != proofs.size()) {
            throw TradeError.ACCEPTANCE_PROOF_INVALID.exception();
        }
        var lines = new ArrayList<>(r.lines());
        for (var line : lines) {
            if (line == null || !("SALE".equals(line.itemKind()) || "GIFT".equals(line.itemKind()))
                    || line.lineId() <= 0 || line.acceptedQty() < 0 || line.rejectedQty() < 0) {
                throw TradeError.ACCEPTANCE_QUANTITY_INVALID.exception();
            }
        }
        lines.sort(SOURCE);
        for (int i = 1; i < lines.size(); i++) {
            if (SOURCE.compare(lines.get(i - 1), lines.get(i)) == 0) throw TradeError.ACCEPTANCE_LINE_DUPLICATE.exception();
        }
        return new Acceptance(r.orderNo(), r.shipmentNo(), r.acceptanceNo(), r.acceptMode(), r.confirmerId(),
                r.acceptedAt().truncatedTo(ChronoUnit.MICROS), proofs.stream().sorted().toList(), List.copyOf(lines));
    }

    private static boolean number(String value, int length) {
        return value != null && value.length() <= length && NUMBER.matcher(value).matches();
    }
}
