package com.rigour.mall.usecase.hawk;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.hawk.HawkTransport;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** 会员身份只从认证会话及已核验档案取得，按公开字段投影台球服务响应。 */
@Service
public class HawkRenewals {
    private final MemberHawkQueries members;
    private final HawkTransport transport;
    private final ObjectMapper json;

    public HawkRenewals(MemberHawkQueries members, HawkTransport transport, ObjectMapper json) {
        this.members = members;
        this.transport = transport;
        this.json = json;
    }

    @Schema(name = "HawkRenewalSummary")
    public record Summary(
            @Schema(description = "设备数量") Stats stats,
            @Schema(description = "本人有效待付款单数") long pendingCount) {}

    @Schema(name = "HawkRenewalStats")
    public record Stats(
            @Schema(description = "总台数") long total,
            @Schema(description = "采购台数") long purchase,
            @Schema(description = "租用及续租台数") long rent,
            @Schema(description = "售后处理中或待确认台数") long afterSale) {}

    @Schema(name = "HawkRenewalPlan")
    public record Plan(
            @Schema(description = "套餐ID") String id,
            @Schema(description = "months固定或custom自定义") String type,
            @Schema(description = "固定月份数") Integer months,
            @Schema(description = "套餐价或月价（元）") BigDecimal price,
            @Schema(description = "套餐版本") int version) {}

    @Schema(name = "HawkRenewalPlans")
    public record Plans(
            @Schema(description = "发布版本") long revision,
            @Schema(description = "生效套餐") List<Plan> packages) {}

    @Schema(name = "HawkRenewalLine")
    public record Line(
            @Schema(description = "设备ID") int deviceId,
            @Schema(description = "设备序列号") String sn,
            @Schema(description = "设备名称") String name,
            @Schema(description = "原截止日期") String originalEnd,
            @Schema(description = "计划或已生效截止日期") String newEnd,
            @Schema(description = "续租月数") int months,
            @Schema(description = "金额（元）") BigDecimal amount) {}

    @Schema(name = "HawkRenewalQuote")
    public record Quote(
            @Schema(description = "报价ID") String quoteId,
            @Schema(description = "报价截止（上海时间）") String quoteExpiresAt,
            @Schema(description = "套餐ID") String packageId,
            @Schema(description = "设备数") int deviceCount,
            @Schema(description = "合计（元）") BigDecimal totalAmount,
            @Schema(description = "逐台报价") List<Line> lines) {
        public Quote {
            quoteExpiresAt = timestamp(quoteExpiresAt);
            lines = lines == null ? List.of() : List.copyOf(lines);
        }
    }

    @Schema(name = "HawkRenewalOrder")
    public record Order(
            @Schema(description = "续约单号") String orderNo,
            @Schema(description = "俱乐部ID") int clubId,
            @Schema(description = "MALL_MINI商城或BILLIARDS_MINI助手") String orderSource,
            @Schema(description = "套餐ID") String packageId,
            @Schema(description = "套餐类型") String type,
            @Schema(description = "单价（元）") BigDecimal price,
            @Schema(description = "设备数") int deviceCount,
            @Schema(description = "合计（元）") BigDecimal totalAmount,
            @Schema(description = "UNPAID待付或PAID已付或CLOSED已关闭") String payStatus,
            @Schema(description = "PENDING待处理或SUCCESS生效或ERROR异常") String fulfillStatus,
            @Schema(description = "下单时间") String createdAt,
            @Schema(description = "付款截止时间") String expiresAt,
            @Schema(description = "付款时间") String paidAt,
            @Schema(description = "生效时间") String fulfilledAt,
            @Schema(description = "关单原因") String closeReason,
            @Schema(description = "异常代码") String errorCode,
            @Schema(description = "本人下单") boolean isOwner,
            @Schema(description = "商城可支付") boolean canPay,
            @Schema(description = "商城可取消") boolean canCancel,
            @Schema(description = "详情逐台明细") List<Line> lines) {
        public Order {
            createdAt = timestamp(createdAt);
            expiresAt = timestamp(expiresAt);
            paidAt = timestamp(paidAt);
            fulfilledAt = timestamp(fulfilledAt);
            lines = lines == null ? List.of() : List.copyOf(lines);
        }
    }

    @Schema(name = "HawkRenewalOrders")
    public record Orders(
            @Schema(description = "续约订单") @JsonAlias("records") List<Order> items,
            @Schema(description = "总数") long total,
            @Schema(description = "当前页") @JsonAlias("pageNum") int page,
            @Schema(description = "分页大小") @JsonAlias("pageSize") int size) {}

    @Schema(name = "HawkRenewalPayment")
    public record Payment(
            @Schema(description = "微信商户订单号") String outTradeNo,
            @Schema(description = "截止时间") String expiresAt,
            @Schema(description = "时间戳秒") String timeStamp,
            @Schema(description = "随机串") String nonceStr,
            @Schema(description = "预支付参数") @JsonProperty("package") String packageValue,
            @Schema(description = "RSA签名类型") String signType,
            @Schema(description = "支付签名") String paySign) {
        public Payment {
            expiresAt = timestamp(expiresAt);
        }
    }

    @Schema(name = "HawkRenewalAdminRecord")
    public record AdminRecord(
            @Schema(description = "俱乐部名称") String clubName,
            @Schema(description = "俱乐部ID") int clubId,
            @Schema(description = "续约订单号") String orderNo,
            @Schema(description = "MALL_MINI商城或BILLIARDS_MINI助手") String orderSource,
            @Schema(description = "支付状态") String payStatus,
            @Schema(description = "生效状态") String fulfillStatus,
            @Schema(description = "设备数量") int deviceCount,
            @Schema(description = "金额（元）") BigDecimal totalAmount,
            @Schema(description = "下单时间") String createdAt,
            @Schema(description = "付款时间") String paidAt,
            @Schema(description = "生效时间") String fulfilledAt,
            @Schema(description = "异常代码") String errorCode,
            @Schema(description = "按订单号查询时返回逐台明细") List<Line> lines) {
        public AdminRecord {
            createdAt = timestamp(createdAt);
            paidAt = timestamp(paidAt);
            fulfilledAt = timestamp(fulfilledAt);
            lines = lines == null ? List.of() : List.copyOf(lines);
        }
    }

    @Schema(name = "HawkRenewalAdminPage")
    public record AdminPage(
            @Schema(description = "订单记录") List<AdminRecord> items,
            @Schema(description = "条数") long total,
            @Schema(description = "当前页") @JsonAlias("pageNum") int page,
            @Schema(description = "每页大小") @JsonAlias("pageSize") int size) {}

    private static String timestamp(String value) {
        if (value == null) {
            return null;
        }
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                .atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    public <T> T member(MiniBuyerPrincipal buyer, String action, Object inputs, Class<T> type) {
        ObjectNode body = json.valueToTree(inputs);
        body.put("phone", members.verifiedPhone(buyer.userId()));
        if (List.of("create", "pay", "sync", "cancel").contains(action)) {
            if (buyer.openId() == null || buyer.openId().isBlank() || buyer.appId() == null || buyer.appId().isBlank()) {
                throw BizException.unauthorized("请重新通过商城微信登录");
            }
            body.put("openId", buyer.openId()).put("appId", buyer.appId());
        }
        var data = transport.renewal(action, buyer.userId(), body);
        T value = decode(data, type);
        if (value instanceof Payment payment && (payment.paySign() == null || payment.paySign().isBlank()
                || payment.packageValue() == null || !payment.packageValue().startsWith("prepay_id=")
                || !"RSA".equals(payment.signType()) || payment.timeStamp() == null || payment.nonceStr() == null
                || !body.path("orderNo").asString().equals(payment.outTradeNo()))) {
            throw HawkTransport.failure();
        }
        if (value instanceof Order order && (order.orderNo() == null || order.totalAmount() == null
                || (body.has("orderNo") && !body.path("orderNo").asString().equals(order.orderNo())))) {
            throw HawkTransport.failure();
        }
        return value;
    }

    public AdminPage records(long staffId, Object filters) {
        ObjectNode body = json.valueToTree(filters);
        body.put("pageNum", body.path("page").asInt());
        body.put("pageSize", body.path("size").asInt());
        body.remove("page");
        body.remove("size");
        return decode(transport.post("renewal-records", staffId, body), AdminPage.class);
    }

    private <T> T decode(JsonNode data, Class<T> type) {
        try {
            return json.treeToValue(data, type);
        } catch (JacksonException ex) {
            throw HawkTransport.failure();
        }
    }
}
