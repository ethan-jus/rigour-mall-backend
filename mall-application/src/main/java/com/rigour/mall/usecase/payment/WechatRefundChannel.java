package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.FinanceNumber;
import com.rigour.mall.finance.api.OrderReturns;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.integration.wechatpay.WechatPayErrors;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.Receipt;
import com.rigour.mall.usecase.finance.returns.RefundReconciliation.State;
import com.rigour.mall.usecase.finance.returns.SalesReturns.Attempt;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 微信支付原路退款渠道适配：以原 TK 幂等申请退款，查单优先于投递。
 * 时间列统一取自数据库 UTC，成功时间收敛到记录区间内保证重放稳定；
 * 申请被拒绝时先查单确认渠道从未受理才允许结论为失败。
 */
@Component
@ConditionalOnProperty(prefix = "mall.wechat.pay", name = "enabled", havingValue = "true")
public class WechatRefundChannel implements RefundReconciliation.Channel {
    private static final Logger LOG = LoggerFactory.getLogger(WechatRefundChannel.class);
    // WXQ_ 只来自核过原支付、交易号和金额的查单结果。申请拒绝码始终以 WX_ 开头。
    private static final String FAILURE_CLOSED = "WXQ_REFUND_CLOSED";
    private static final String FAILURE_ABNORMAL = "WX_REFUND_ABNORMAL";

    private final WechatPayProperties properties;
    private final OrderReturns returns;
    private final WechatPayClient client;

    public WechatRefundChannel(WechatPayProperties properties, OrderReturns returns, WechatPayClient client) {
        this.properties = properties;
        this.returns = returns;
        this.client = client;
    }

    @Override
    public Receipt submit(Attempt attempt) {
        if (!ready(attempt)) {
            return unknown(attempt);
        }
        var expected = expectedPayment(attempt);
        if (expected == null) return unknown(attempt);
        try {
            var submit = client.refund(expected.order());
            if (!expected.transactionId().equals(submit.transactionId())) {
                LOG.error("微信退款受理返回的原支付交易号不一致，保留原轮次待查，退款单号={}", attempt.refundNo());
                return unknown(attempt);
            }
            if (submit.refundId() == null || !FinanceNumber.validExternalSerial(submit.refundId())) {
                LOG.error("微信退款受理响应缺少有效退款单号，退款单号={}", attempt.refundNo());
                return unknown(attempt);
            }
            var window = returns.receiptWindow(attempt.refundNo(), attempt.attemptNo());
            if (window == null || window.databaseNow() == null) {
                LOG.error("微信退款受理后未找到尝试记录时间，退款单号={}", attempt.refundNo());
                return unknown(attempt);
            }
            return new Receipt(attempt, State.PROCESSING, submit.refundId(), instant(window.databaseNow()));
        } catch (WechatPayException error) {
            String code = error.upstreamCode();
            if (error.kind() == WechatPayException.Kind.REJECTED) {
                if (code != null && WechatPayErrors.CONFIG_ERRORS.contains(code)) {
                    LOG.error("微信退款申请配置或权限异常，退款单号={}，错误码={}", attempt.refundNo(), code);
                    return unknown(attempt);
                }
                LOG.warn("微信退款申请被拒绝，先查单确认是否受理，退款单号={}，错误码={}", attempt.refundNo(), code);
                var verified = query(attempt);
                if (verified.state() != State.NOT_FOUND) {
                    return verified;
                }
                var window = returns.receiptWindow(attempt.refundNo(), attempt.attemptNo());
                if (window == null || window.databaseNow() == null) {
                    LOG.error("微信退款拒绝后未找到尝试记录时间，退款单号={}", attempt.refundNo());
                    return unknown(attempt);
                }
                return new Receipt(attempt, State.FAILED, failureCode(code), instant(window.databaseNow()));
            }
            LOG.error("微信退款申请结果未知，保留轮次待查单，退款单号={}，错误码={}", attempt.refundNo(), code);
            return unknown(attempt);
        }
    }

    private record ExpectedPayment(WechatPayClient.RefundOrder order, String transactionId) {}

    private ExpectedPayment expectedPayment(Attempt attempt) {
        var matches = returns.payments(attempt.orderNo()).stream()
                .filter(p -> attempt.paymentNo() != null && attempt.paymentNo().equals(p.number()))
                .limit(2).toList();
        var payment = matches.size() == 1 ? matches.getFirst() : null;
        if (payment == null || !FinanceNumber.validExternalSerial(payment.channelNo())
                || payment.amount() == null || attempt.amount() == null
                || payment.amount().signum() <= 0 || attempt.amount().signum() <= 0
                || attempt.amount().compareTo(payment.amount()) > 0) {
            LOG.error("微信退款缺少可核验的原支付流水，退款单号={}", attempt.refundNo());
            return null;
        }
        long totalFen;
        long refundFen;
        try {
            totalFen = payment.amount().movePointRight(2).longValueExact();
            refundFen = attempt.amount().movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            LOG.error("微信退款金额精度无效，退款单号={}", attempt.refundNo());
            return null;
        }
        if (refundFen <= 0 || totalFen <= 0 || refundFen > totalFen) {
            LOG.error("微信退款金额超出原支付范围，退款单号={}", attempt.refundNo());
            return null;
        }
        return new ExpectedPayment(new WechatPayClient.RefundOrder(attempt.paymentNo(), attempt.refundNo(),
                refundFen, totalFen), payment.channelNo());
    }

    @Override
    public Receipt query(Attempt attempt) {
        if (!ready(attempt)) {
            return unknown(attempt);
        }
        WechatPayClient.RefundStatus status;
        try {
            status = client.queryRefund(attempt.refundNo());
        } catch (WechatPayException error) {
            LOG.error("微信退款查单失败，退款单号={}，错误码={}", attempt.refundNo(), error.upstreamCode());
            return unknown(attempt);
        }
        if ("NOT_EXIST".equals(status.status())) {
            return new Receipt(attempt, State.NOT_FOUND, null, null);
        }
        // 同一 TK 的错单、错金额或缺凭据不能触发入账，也不能被视为渠道从未受理。
        var expected = expectedPayment(attempt);
        if (expected == null || !expected.order().equals(status.evidence())
                || !expected.transactionId().equals(status.transactionId())) {
            LOG.error("微信退款查单与原支付或本次退款不符，保留原轮次待核对，退款单号={}", attempt.refundNo());
            return unknown(attempt);
        }
        var window = returns.receiptWindow(attempt.refundNo(), attempt.attemptNo());
        if (window == null || window.databaseNow() == null) {
            LOG.error("微信退款查单未找到尝试记录时间，退款单号={}", attempt.refundNo());
            return unknown(attempt);
        }
        return switch (status.status()) {
            case "SUCCESS" -> succeeded(attempt, status, window);
            case "PROCESSING" -> processing(attempt, status, window);
            case "CLOSED" -> failed(attempt, FAILURE_CLOSED, window);
            case "ABNORMAL" -> {
                LOG.error("微信退款结果为 ABNORMAL，需人工核对渠道原因，退款单号={}", attempt.refundNo());
                yield failed(attempt, FAILURE_ABNORMAL, window);
            }
            default -> {
                LOG.error("微信退款查单返回未识别状态，退款单号={}", attempt.refundNo());
                yield unknown(attempt);
            }
        };
    }

    private Receipt succeeded(Attempt attempt, WechatPayClient.RefundStatus status,
                              OrderReturns.ReceiptWindow window) {
        if (status.refundId() == null || !FinanceNumber.validExternalSerial(status.refundId())) {
            LOG.error("微信退款成功但缺少有效退款单号，退款单号={}", attempt.refundNo());
            return unknown(attempt);
        }
        LocalDateTime time = recordedRefundedAt(attempt);
        if (time == null) {
            LocalDateTime lower = window.startedAt();
            if (window.notifiedAt() != null && (lower == null || window.notifiedAt().isAfter(lower))) {
                lower = window.notifiedAt();
            }
            LocalDateTime candidate = status.successTime() == null ? window.databaseNow()
                    : utcLocal(status.successTime());
            if (lower != null && candidate.isBefore(lower)) {
                candidate = lower;
            }
            if (candidate.isAfter(window.databaseNow())) {
                candidate = window.databaseNow();
            }
            time = candidate;
        }
        return new Receipt(attempt, State.SUCCEEDED, status.refundId(), instant(time));
    }

    private Receipt processing(Attempt attempt, WechatPayClient.RefundStatus status,
                               OrderReturns.ReceiptWindow window) {
        String reference = status.refundId() != null && FinanceNumber.validExternalSerial(status.refundId())
                ? status.refundId() : null;
        LocalDateTime time = window.notifiedAt() != null ? window.notifiedAt() : window.databaseNow();
        return new Receipt(attempt, State.PROCESSING, reference, instant(time));
    }

    private Receipt failed(Attempt attempt, String failureCode, OrderReturns.ReceiptWindow window) {
        LocalDateTime time = window.notifiedAt() != null ? window.notifiedAt() : window.databaseNow();
        return new Receipt(attempt, State.FAILED, failureCode, instant(time));
    }

    private LocalDateTime recordedRefundedAt(Attempt attempt) {
        return returns.entries(attempt.orderNo()).stream()
                .filter(e -> attempt.refundNo().equals(e.refundNo()))
                .filter(e -> "SUCCEEDED".equals(e.refundStatus()) && e.refundedAt() != null)
                .map(OrderReturns.Entry::refundedAt)
                .findFirst().orElse(null);
    }

    private boolean ready(Attempt attempt) {
        if (attempt == null || attempt.refundNo() == null) {
            return false;
        }
        if (!properties.ready()) {
            LOG.error("微信支付未启用或配置无效，无法处理退款，退款单号={}", attempt.refundNo());
            return false;
        }
        return true;
    }

    private static Receipt unknown(Attempt attempt) {
        return attempt == null ? null : new Receipt(attempt, State.UNKNOWN, null, null);
    }

    private static LocalDateTime utcLocal(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    private static Instant instant(LocalDateTime utc) {
        return utc.toInstant(ZoneOffset.UTC);
    }

    private static String failureCode(String upstreamCode) {
        String base = upstreamCode == null || upstreamCode.isBlank() ? "UNKNOWN"
                : upstreamCode.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        // 历史失败码仍用于阻止矛盾凭据重发，普通拒绝即使同名也不能误触发。
        String value = switch (base) {
            case "REFUND_CLOSED", "REFUND_ABNORMAL" -> "WX_REJECTED_" + base;
            default -> "WX_" + base;
        };
        return value.length() > 60 ? value.substring(0, 60) : value;
    }
}
