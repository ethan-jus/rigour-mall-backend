package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.foundation.PrefixedId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 仅供已授权的退货售后使用。销售可以查看清算进度，不能代替支付渠道确认到账。 */
@Service
public class AfterSaleSettlement {
    private static final PrefixedId REFUND = new PrefixedId("TK");
    private static final PrefixedId PAYMENT = new PrefixedId("ZF");
    private static final Result NOT_POSTED = new Result("NOT_POSTED", null, null, "待清算，核收后仍未生成记录请联系财务核实");
    private static final Result DIFFERENCE = new Result("NOT_POSTED", null, null,
            "实购商品退货核收有差异，请先核实，尚未清算");
    private static final Result REVIEW = new Result("REVIEW", null, null, "清算记录与凭据不一致，请联系财务核实");
    // 公共售后以 NOT_POSTED 判断人工清算入口，待办仅补充说明，不改变清算或结案权限。
    private static final Result MANUAL = new Result("NOT_POSTED", null, null, "退货清算已转财务核实，尚未入账");
    private final SalesReturns sales;
    private final OrderReturns returns;
    private final AfterSaleCases cases;

    AfterSaleSettlement(SalesReturns sales, OrderReturns returns, AfterSaleCases cases) {
        this.sales = sales;
        this.returns = returns;
        this.cases = cases;
    }

    /** 金额为本次清算金额（元）。只展示商户退款单号，不返回原支付、渠道流水或失败代码。 */
    @Schema(name = "AfterSaleSettlementResult")
    public record Result(String status, BigDecimal amount, String refundNo, String message) {}

    public static Result notPosted() {
        return NOT_POSTED;
    }

    public Result status(String orderNo, String afterSaleNo) {
        return statuses(orderNo).getOrDefault(afterSaleNo, NOT_POSTED);
    }

    /** 已入账记录（包括凭据冲突）优先。待办只说明尚无调整记录的实购退货。 */
    public Map<String, Result> statuses(String orderNo) {
        var results = posted(orderNo);
        var heads = cases.heads(orderNo);
        for (var no : reviews(returns, orderNo, heads, results.keySet())) {
            results.put(no, MANUAL);
        }
        // 仅解释未入账的实购差异。入账记录及财务待办优先，赠品单独核对。
        var inspecting = heads.stream().filter(h -> orderNo.equals(h.orderNo()) && "RETURN_REFUND".equals(h.type())
                        && "INSPECTING".equals(h.status()) && h.no() != null && !results.containsKey(h.no()))
                .map(AfterSaleCases.Head::no).collect(Collectors.toSet());
        if (!inspecting.isEmpty()) {
            for (var item : cases.items(List.of(orderNo))) {
                if (orderNo.equals(item.orderNo()) && inspecting.contains(item.no())
                        && "SALE".equals(item.kind()) && "DIFFERENCE".equals(item.progress())) {
                    results.put(item.no(), DIFFERENCE);
                }
            }
        }
        return Map.copyOf(results);
    }

    static Set<String> reviews(OrderReturns returns, String orderNo, List<AfterSaleCases.Head> heads,
                               Set<String> posted) {
        var pending = heads.stream().filter(h -> orderNo.equals(h.orderNo()) && "RETURN_REFUND".equals(h.type())
                        && ("INSPECTING".equals(h.status()) || "COMPLETED".equals(h.status()))
                        && h.no() != null && !posted.contains(h.no()))
                .map(AfterSaleCases.Head::no).collect(Collectors.toSet());
        if (pending.isEmpty()) return Set.of();
        pending.retainAll(Set.copyOf(returns.reviewPostings(orderNo, List.copyOf(pending))));
        return pending;
    }

    private Map<String, Result> posted(String orderNo) {
        var results = new HashMap<String, Result>();
        for (var entry : returns.entries(orderNo)) {
            if (entry.afterSaleNo() != null) {
                results.merge(entry.afterSaleNo(), result(orderNo, entry), (first, duplicate) -> REVIEW);
            }
        }
        return results;
    }

    /** 全部正常核收并核实回库后调用。共用调用方事务及已有清算防重，不在事务中请求外部支付渠道。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result settle(String orderNo, String afterSaleNo) {
        sales.settle(orderNo, afterSaleNo);
        // 写入后只以实际财务调整作为依据，不读取展示用的人工核实提示。
        var current = posted(orderNo).getOrDefault(afterSaleNo, NOT_POSTED);
        require(current != NOT_POSTED && current != REVIEW, FinanceError.RETURN_SETTLEMENT_MISMATCH);
        return current;
    }

    /** 销售结案前持原单锁复核实收、分摊、应收、占额及原支付，任何凭证缺失均阻止结案。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void verifyClose(String orderNo, String afterSaleNo) {
        var entry = sales.verifyPosted(orderNo, afterSaleNo);
        var current = result(orderNo, entry);
        require(afterSaleNo.equals(entry.afterSaleNo())
                && ("ADJUSTED".equals(current.status()) || "REFUNDED".equals(current.status())),
                FinanceError.RETURN_EVIDENCE_MISSING);
    }

    /** 买家和销售共用凭据核对规则。买家另需区分渠道已受理和待发起。 */
    static boolean requiresReview(String orderNo, Entry entry) {
        return result(orderNo, entry) == REVIEW;
    }

    private static Result result(String orderNo, Entry entry) {
        if (!orderNo.equals(entry.orderNo()) || entry.receivableNo() == null || entry.receivableNo().isBlank()
                || entry.amount() == null || entry.amount().signum() <= 0) {
            return REVIEW;
        }
        if ("REDUCE_RECEIVABLE".equals(entry.kind())) {
            return "COMPLETED".equals(entry.status()) && entry.refundNo() == null
                    ? new Result("ADJUSTED", entry.amount(), null, "应收已冲减，授信占额已释放") : REVIEW;
        }
        if (!"REFUND_CASH".equals(entry.kind()) || REFUND.parse(entry.refundNo()).isEmpty()
                || PAYMENT.parse(entry.paymentNo()).isEmpty() || entry.refundAmount() == null
                || entry.amount().compareTo(entry.refundAmount()) != 0 || entry.attemptNo() == null
                || entry.attemptNo() < 1 || entry.refundStatus() == null
                || !entry.refundStatus().equals(entry.attemptStatus())) {
            return REVIEW;
        }
        // 退款单与当前轮次均须收到一致的成功回执，历史缺轮次或仅财务主单完成不能放行。
        if ("COMPLETED".equals(entry.status()) && "SUCCEEDED".equals(entry.refundStatus())
                && FinanceNumber.validExternalSerial(entry.channelNo()) && entry.refundedAt() != null
                && entry.refundedAt().equals(entry.notifiedAt()) && entry.failureCode() == null) {
            return new Result("REFUNDED", entry.amount(), entry.refundNo(), "原路退款成功");
        }
        if (!"PENDING".equals(entry.status()) || entry.channelNo() != null || entry.refundedAt() != null) {
            return REVIEW;
        }
        if ("FAILED".equals(entry.refundStatus()) && entry.notifiedAt() != null
                && FinanceNumber.validExternalSerial(entry.failureCode())) {
            return new Result("FAILED", entry.amount(), entry.refundNo(), "原路退款失败，请联系财务处理");
        }
        if (entry.failureCode() == null && ("PENDING".equals(entry.refundStatus()) && entry.notifiedAt() == null
                || "PROCESSING".equals(entry.refundStatus()) && entry.notifiedAt() != null)) {
            return new Result("PENDING", entry.amount(), entry.refundNo(), "已生成退款单，等待渠道确认");
        }
        return REVIEW;
    }
}
