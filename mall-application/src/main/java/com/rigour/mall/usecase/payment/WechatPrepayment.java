package com.rigour.mall.usecase.payment;

import com.rigour.mall.finance.api.FinanceError;
import com.rigour.mall.finance.api.PaymentTransactions;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.identity.api.CustomerError;
import com.rigour.mall.identity.api.MemberAuth;
import com.rigour.mall.integration.wechatpay.WechatPayClient;
import com.rigour.mall.integration.wechatpay.WechatPayErrors;
import com.rigour.mall.integration.wechatpay.WechatPayException;
import com.rigour.mall.integration.wechatpay.WechatPayProperties;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.finance.ledger.CreditWechatSettlement;
import com.rigour.mall.usecase.trade.CashPaymentPreparation;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 小程序现金单和账期还款微信预支付编排。
 * 外部查单/关单/下单均在数据库事务外执行；同一订单 + 报价版本至多一条有效流水，
 * 并发预支付由订单锁串行化并在锁内复核流水，订单提交以先落 PENDING 流水再调渠道保证可追溯。
 */
@Service
public class WechatPrepayment {
    private static final Logger LOG = LoggerFactory.getLogger(WechatPrepayment.class);
    private static final int MAX_ROUNDS = 3;
    private static final long REPAYMENT_WINDOW_SECONDS = 15 * 60;
    private static final long MIN_REMAINING_SECONDS = 60;

    private final WechatPayProperties properties;
    private final CashPaymentPreparation preparation;
    private final CreditWechatSettlement credit;
    private final PaymentTransactions payments;
    private final WechatPayClient client;
    private final MemberAuth members;
    private final CheckoutBuyerReads buyers;
    private final TradeOrderReads orders;
    private final WechatPaymentSettlement settlement;
    private final IdGenerator ids;
    private final Clock clock;
    private final TransactionTemplate tx;

    private enum Outcome { PAID, CLOSED_RETRY, WAIT }

    private record Created(String orderNo, String txnNo, long amountFen, Instant expireAt) {}

    @Autowired
    WechatPrepayment(WechatPayProperties properties, CashPaymentPreparation preparation,
                     PaymentTransactions payments, WechatPayClient client, MemberAuth members,
                     CheckoutBuyerReads buyers, TradeOrderReads orders, WechatPaymentSettlement settlement,
                     IdGenerator ids, CreditWechatSettlement credit, PlatformTransactionManager transactions) {
        this(properties, preparation, payments, client, members, buyers, orders, settlement, ids,
                credit, Clock.systemUTC(), transactions);
    }

    WechatPrepayment(WechatPayProperties properties, CashPaymentPreparation preparation,
                     PaymentTransactions payments, WechatPayClient client, MemberAuth members,
                     CheckoutBuyerReads buyers, TradeOrderReads orders, WechatPaymentSettlement settlement,
                     IdGenerator ids, CreditWechatSettlement credit, Clock clock,
                     PlatformTransactionManager transactions) {
        this.credit = credit;
        this.properties = properties;
        this.preparation = preparation;
        this.payments = payments;
        this.client = client;
        this.members = members;
        this.buyers = buyers;
        this.orders = orders;
        this.settlement = settlement;
        this.ids = ids;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 发起或继续本人待支付现金单的微信支付。
     * 已有有效流水时先查单决定：已支付转统一入账，已关闭才允许创建新版本流水，结果不明禁止换单号重下。
     */
    public WechatPayClient.JsapiPay prepay(long buyerId, String appId, String openId, String orderNo,
                                           int pricingVersion) {
        return start(buyerId, appId, openId, orderNo, pricingVersion, OrderSettlementMode.CASH);
    }

    /** 仅本人单笔还款，不能以现金支付入口代替。 */
    public WechatPayClient.JsapiPay repay(long buyerId, String appId, String openId, String orderNo,
                                          int pricingVersion) {
        return start(buyerId, appId, openId, orderNo, pricingVersion, OrderSettlementMode.CREDIT);
    }

    private WechatPayClient.JsapiPay start(long buyerId, String appId, String openId, String orderNo,
                                           int pricingVersion, OrderSettlementMode mode) {
        if (!properties.ready()) {
            throw FinanceError.WECHAT_PAY_DISABLED.exception();
        }
        if (appId == null || !appId.equals(properties.appId()) || openId == null
                || !openId.matches("[A-Za-z0-9_-]{1,128}") || !members.ownsBinding(buyerId, appId, openId)) {
            throw CustomerError.MEMBER_WECHAT_BINDING_MISSING.exception();
        }
        if (orderNo == null || !orderNo.matches("[A-Za-z0-9._-]{1,32}")) {
            throw TradeError.ORDER_NUMBER_FORMAT_INVALID.exception();
        }
        if (pricingVersion < 1) {
            throw TradeError.PRICING_VERSION_INVALID.field("pricingVersion");
        }
        var buyer = buyers.findActiveBuyer(buyerId);
        if (buyer == null || buyer.userNo() == null) {
            throw TradeError.MEMBER_UNAVAILABLE.exception();
        }
        var order = orders.find(orderNo);
        if (order == null || !orderNo.equals(order.orderNo()) || !buyer.userNo().equals(order.userNo())) {
            throw TradeError.ORDER_INVISIBLE.exception();
        }
        if (order.settlementMode() != mode) {
            throw TradeError.PAYMENT_NOT_ALLOWED.exception();
        }
        if (!Objects.equals(order.pricingVersion(), pricingVersion)
                || order.payableAmount() == null || order.payableAmount().signum() <= 0) {
            throw TradeError.PAYMENT_PRICE_CHANGED.exception();
        }
        String description = mode == OrderSettlementMode.CREDIT ? "商城账期还款 " + orderNo : description(order);

        for (int round = 0; round < MAX_ROUNDS; round++) {
            var txns = payments.all(orderNo);
            if (txns.stream().anyMatch(t -> PaymentTransactions.STATUS_SUCCEEDED.equals(t.status()))) {
                var succeeded = txns.stream()
                        .filter(t -> PaymentTransactions.STATUS_SUCCEEDED.equals(t.status())).findFirst().orElseThrow();
                verifyPayment(order, succeeded);
                if (succeeded.channelTxnNo() != null && succeeded.paidAt() != null) {
                    settlement.confirmPaid(orderNo, succeeded.txnNo(), succeeded.channelTxnNo(), succeeded.paidAt());
                }
                throw TradeError.PAYMENT_NOT_ALLOWED.exception();
            }
            if (txns.stream().anyMatch(t -> PaymentTransactions.STATUS_RECONCILE_NEEDED.equals(t.status()))) {
                throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
            }
            var pending = txns.stream().filter(t -> PaymentTransactions.STATUS_PENDING.equals(t.status())).toList();
            if (!pending.isEmpty()) {
                if (pending.size() > 1) {
                    LOG.warn("同一订单存在多个待支付流水，暂停新支付，订单号={}，数量={}", orderNo, pending.size());
                    throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
                }
                var active = pending.getFirst();
                verifyPayment(order, active);
                var outcome = resolvePending(active, mode == OrderSettlementMode.CREDIT);
                if (outcome == Outcome.PAID) {
                    throw TradeError.PAYMENT_NOT_ALLOWED.exception();
                }
                if (outcome == Outcome.WAIT) {
                    throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
                }
                continue;
            }
            Created created = create(buyerId, order, pricingVersion);
            if (created == null) {
                continue;
            }
            try {
                return client.prepay(new WechatPayClient.JsapiOrder(created.txnNo(), description,
                        created.amountFen(), created.expireAt(), openId));
            } catch (WechatPayException rejected) {
                if (retryAfterRejection(order, created, rejected)) {
                    continue;
                }
            }
        }
        throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
    }

    /** 在已锁定订单的读已提交事务内复核并登记待支付流水；并发已有有效流水时返回空。 */
    private Created create(long buyerId, OrderHead order, int pricingVersion) {
        String orderNo = order.orderNo();
        return tx.execute(status -> {
            var payable = order.settlementMode() == OrderSettlementMode.CREDIT
                    ? new CashPaymentPreparation.Payable(orderNo, pricingVersion, credit.lockAmount(order),
                            clock.instant().plusSeconds(REPAYMENT_WINDOW_SECONDS).truncatedTo(ChronoUnit.SECONDS))
                    : preparation.lockPayable(buyerId, orderNo, pricingVersion);
            if (payable.paymentDeadlineAt() == null
                    || !payable.paymentDeadlineAt().isAfter(clock.instant().plusSeconds(MIN_REMAINING_SECONDS))) {
                throw TradeError.PAYMENT_DEADLINE_PASSED.exception();
            }
            var existing = payments.all(orderNo);
            if (existing.stream().anyMatch(t -> PaymentTransactions.STATUS_PENDING.equals(t.status())
                    || PaymentTransactions.STATUS_SUCCEEDED.equals(t.status())
                    || PaymentTransactions.STATUS_RECONCILE_NEEDED.equals(t.status()))) {
                return null;
            }
            long id = ids.nextId();
            String txnNo = "ZF" + id;
            var amount = BigDecimal.valueOf(payable.amountFen(), 2);
            if (payments.insert(new PaymentTransactions.NewTxn(id, txnNo, orderNo,
                    PaymentTransactions.CHANNEL_WECHAT, PaymentTransactions.CURRENCY_CNY,
                    payable.pricingVersion(), amount,
                    order.settlementMode() == OrderSettlementMode.CREDIT ? utc(payable.paymentDeadlineAt()) : null)) != 1) {
                throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
            }
            return new Created(orderNo, txnNo, payable.amountFen(), payable.paymentDeadlineAt());
        });
    }

    /** 订单与流水分次读取。期间若另一端调价并发起付款，旧请求不得查询、关闭或核销新流水。 */
    private void verifyPayment(OrderHead order, PaymentTransactions.Txn txn) {
        if (!order.orderNo().equals(txn.orderNo()) || !PaymentTransactions.CHANNEL_WECHAT.equals(txn.channel())
                || txn.txnNo() == null || txn.txnNo().isBlank()) {
            throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
        }
        if (order.settlementMode() == OrderSettlementMode.CREDIT && payments.repaymentExpiry(txn.txnNo()) == null) {
            throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
        }
        if (!order.pricingVersion().equals(txn.priceVersion())
                || txn.amount() == null || txn.amount().signum() <= 0
                || (order.settlementMode() == OrderSettlementMode.CASH
                    ? order.payableAmount().compareTo(txn.amount()) != 0
                    : order.payableAmount().compareTo(txn.amount()) < 0)) {
            throw TradeError.PAYMENT_PRICE_CHANGED.exception();
        }
    }

    /** 超过还款窗口后补查，未创建的微信单此时也已无法再用原截止时间下单。 */
    void recoverExpired(PaymentTransactions.Txn txn) {
        if (PaymentTransactions.STATUS_SUCCEEDED.equals(txn.status())) {
            settlement.confirmPaid(txn.orderNo(), txn.txnNo(), txn.channelTxnNo(), txn.paidAt());
        } else {
            resolvePending(txn, false);
        }
    }

    private Outcome resolvePending(PaymentTransactions.Txn txn, boolean activeCredit) {
        WechatPayClient.PaymentStatus status;
        try {
            status = client.query(txn.txnNo());
        } catch (WechatPayException error) {
            if (error.kind() == WechatPayException.Kind.DISABLED) {
                throw FinanceError.WECHAT_PAY_DISABLED.exception();
            }
            LOG.warn("微信支付查单失败，保留待支付流水，流水号={}，错误码={}", txn.txnNo(), error.upstreamCode());
            return Outcome.WAIT;
        }
        if (conflictingAmount(txn, status)) {
            return Outcome.WAIT;
        }
        // 另一请求可能刚提交本地流水、尚未发出微信请求，此时查无此单不能换号重下。
        if (activeCredit && ("NOT_EXIST".equals(status.tradeState()) || "USERPAYING".equals(status.tradeState()))) {
            return Outcome.WAIT;
        }
        return switch (status.tradeState()) {
            case "SUCCESS" -> paid(txn, status);
            case "CLOSED", "NOT_EXIST", "REVOKED" -> closeLocal(txn);
            case "PAYERROR" -> failLocal(txn);
            case "NOTPAY", "USERPAYING" -> closeThenRequery(txn);
            default -> {
                LOG.warn("微信支付查单返回未识别状态，保留待支付流水，流水号={}，状态={}", txn.txnNo(), status.tradeState());
                yield Outcome.WAIT;
            }
        };
    }

    private Outcome closeThenRequery(PaymentTransactions.Txn txn) {
        try {
            client.close(txn.txnNo());
        } catch (WechatPayException error) {
            if (error.kind() == WechatPayException.Kind.DISABLED) {
                throw FinanceError.WECHAT_PAY_DISABLED.exception();
            }
            boolean orderPaid = error.kind() == WechatPayException.Kind.REJECTED
                    && ("ORDERPAID".equals(error.upstreamCode()) || "ORDER_PAID".equals(error.upstreamCode()));
            if (!orderPaid) {
                LOG.warn("微信支付关单未确认，保留待支付流水，流水号={}，错误码={}", txn.txnNo(), error.upstreamCode());
                return Outcome.WAIT;
            }
        }
        WechatPayClient.PaymentStatus after;
        try {
            after = client.query(txn.txnNo());
        } catch (WechatPayException error) {
            if (error.kind() == WechatPayException.Kind.DISABLED) {
                throw FinanceError.WECHAT_PAY_DISABLED.exception();
            }
            LOG.warn("微信支付关单后查单失败，保留待支付流水，流水号={}，错误码={}", txn.txnNo(), error.upstreamCode());
            return Outcome.WAIT;
        }
        if (conflictingAmount(txn, after)) {
            return Outcome.WAIT;
        }
        return switch (after.tradeState()) {
            case "SUCCESS" -> paid(txn, after);
            case "CLOSED", "NOT_EXIST", "REVOKED" -> closeLocal(txn);
            default -> Outcome.WAIT;
        };
    }

    /** 成功回包在入账前核对并转人工。其他状态若返回了金额，也须核实后才能继续关单或重试。 */
    private static boolean conflictingAmount(PaymentTransactions.Txn txn, WechatPayClient.PaymentStatus status) {
        if (!"SUCCESS".equals(status.tradeState()) && (status.totalFen() != null || status.currency() != null)
                && !WechatPaymentSettlement.matchesAmount(txn, status)) {
            LOG.warn("微信支付查单金额或币种不一致，保留原流水，订单号={}，流水号={}", txn.orderNo(), txn.txnNo());
            return true;
        }
        return false;
    }

    private Outcome paid(PaymentTransactions.Txn txn, WechatPayClient.PaymentStatus status) {
        if (status.transactionId() == null || status.successTime() == null
                || !com.rigour.mall.finance.api.FinanceNumber.validExternalSerial(status.transactionId())) {
            LOG.error("微信支付查单成功但缺少渠道流水号或成功时间，流水号={}", txn.txnNo());
            return Outcome.WAIT;
        }
        if (!WechatPaymentSettlement.matchesAmount(txn, status)) {
            LOG.error("微信支付查单成功但金额或币种不一致，转人工核对，流水号={}", txn.txnNo());
            settlement.flagForReconcile(txn.orderNo(), txn.txnNo());
            return Outcome.WAIT;
        }
        settlement.confirmPaid(txn.orderNo(), txn.txnNo(), status.transactionId(), utc(status.successTime()));
        return Outcome.PAID;
    }

    private Outcome closeLocal(PaymentTransactions.Txn txn) {
        tx.executeWithoutResult(status -> payments.close(txn.orderNo(), txn.txnNo()));
        return Outcome.CLOSED_RETRY;
    }

    private Outcome failLocal(PaymentTransactions.Txn txn) {
        tx.executeWithoutResult(status -> payments.fail(txn.orderNo(), txn.txnNo()));
        return Outcome.CLOSED_RETRY;
    }

    /**
     * 微信下单失败分类：明确参数拒绝置失败；配置或上游繁忙保留待支付；
     * 其余业务拒绝及未知码一律先查单再决定，禁止直接换单号。
     */
    private boolean retryAfterRejection(OrderHead order, Created created, WechatPayException error) {
        if (error.kind() == WechatPayException.Kind.DISABLED) {
            throw FinanceError.WECHAT_PAY_DISABLED.exception();
        }
        if (error.kind() == WechatPayException.Kind.UNKNOWN) {
            LOG.warn("微信支付下单结果未知，保留待支付流水，流水号={}，错误码={}", created.txnNo(), error.upstreamCode());
            throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
        }
        String code = error.upstreamCode();
        if (code != null && WechatPayErrors.PARAM_REJECTED.contains(code)) {
            LOG.warn("微信支付明确拒绝下单参数，流水置失败，流水号={}，错误码={}", created.txnNo(), code);
            tx.executeWithoutResult(status -> payments.fail(created.orderNo(), created.txnNo()));
            throw FinanceError.WECHAT_PAY_REJECTED.exception();
        }
        if (code != null && WechatPayErrors.CONFIG_ERRORS.contains(code)) {
            LOG.error("微信支付配置或权限异常，保留待支付流水，流水号={}，错误码={}", created.txnNo(), code);
            throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
        }
        if (code != null && WechatPayErrors.RETRYABLE.contains(code)) {
            LOG.warn("微信支付上游繁忙或限频，保留待支付流水，流水号={}，错误码={}", created.txnNo(), code);
            throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
        }
        var txn = payments.find(created.txnNo());
        if (txn == null) {
            throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
        }
        if (!created.txnNo().equals(txn.txnNo())) {
            throw FinanceError.PAYMENT_TXN_STATE_CONFLICT.exception();
        }
        verifyPayment(order, txn);
        var outcome = resolvePending(txn, order.settlementMode() == OrderSettlementMode.CREDIT);
        if (outcome == Outcome.PAID) {
            throw TradeError.PAYMENT_NOT_ALLOWED.exception();
        }
        if (outcome == Outcome.CLOSED_RETRY) {
            return true;
        }
        throw FinanceError.WECHAT_PAY_UNKNOWN.exception();
    }

    private String description(OrderHead order) {
        List<com.rigour.mall.trade.api.OrderReadLine> lines = orders.lines(order.id()).stream()
                .filter(line -> "SALE".equals(line.itemKind())).toList();
        if (lines.isEmpty()) {
            return truncate("商城订单 " + order.orderNo(), 127);
        }
        String first = lines.getFirst().productName();
        String base = first == null || first.isBlank() ? "商城订单 " + order.orderNo() : first.strip();
        return truncate(lines.size() == 1 ? base : base + "等" + lines.size() + "项商品", 127);
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static String truncate(String value, int maxCodePoints) {
        if (value.codePointCount(0, value.length()) <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints));
    }
}
