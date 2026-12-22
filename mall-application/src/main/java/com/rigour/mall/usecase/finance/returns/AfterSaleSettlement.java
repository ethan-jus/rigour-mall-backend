package com.rigour.mall.usecase.finance.returns;

import static com.rigour.mall.usecase.finance.returns.ReturnSettlement.require;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.finance.api.OrderReturns.Entry;
import com.rigour.mall.foundation.PrefixedId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 仅供已授权的退货售后使用。销售可以查看清算进度，不能代替支付渠道确认到账。 */
@Service
public class AfterSaleSettlement {
    private static final PrefixedId REFUND = new PrefixedId("TK");
    private static final PrefixedId PAYMENT = new PrefixedId("ZF");
    private static final Result NOT_POSTED = new Result("NOT_POSTED", null, null, "待清算，核收后仍未生成记录请联系财务核实");
    private static final Result REVIEW = new Result("REVIEW", null, null, "清算记录与凭据不一致，请联系财务核实");
    private final SalesReturns sales;
    private final OrderReturns returns;

    AfterSaleSettlement(SalesReturns sales, OrderReturns returns) {
        this.sales = sales;
        this.returns = returns;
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

    /** 一次读取原单下全部售后清算，缺项为尚未入账。整单撤销不属于退货。 */
    public Map<String, Result> statuses(String orderNo) {
        var results = new HashMap<String, Result>();
        for (var entry : returns.entries(orderNo)) {
            if (entry.afterSaleNo() != null) {
                results.merge(entry.afterSaleNo(), result(orderNo, entry), (first, duplicate) -> REVIEW);
            }
        }
        return Map.copyOf(results);
    }

    /** 全部正常核收并核实回库后调用。共用调用方事务及已有清算防重，不在事务中请求外部支付渠道。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result settle(String orderNo, String afterSaleNo) {
        sales.settle(orderNo, afterSaleNo);
        var current = status(orderNo, afterSaleNo);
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
