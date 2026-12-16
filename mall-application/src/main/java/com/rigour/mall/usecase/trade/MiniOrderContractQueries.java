package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.CheckoutContracts;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.OrderWorkflowStatus;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.view.MiniOrderContract;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 用原下单人的会员编号授权，不以当前俱乐部、门店角色或联系人电话替代。 */
@Service
public class MiniOrderContractQueries {
    private static final Pattern VARIABLE = Pattern.compile("[{][{]([^{}]+)[}][}]");
    private static final DateTimeFormatter BEIJING = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));
    private final CheckoutBuyerReads buyers;
    private final TradeOrderReads orders;
    private final CheckoutContracts contracts;
    private final OrderContractFiles files;

    MiniOrderContractQueries(CheckoutBuyerReads buyers, TradeOrderReads orders, CheckoutContracts contracts,
                             OrderContractFiles files) {
        this.buyers = buyers;
        this.orders = orders;
        this.contracts = contracts;
        this.files = files;
    }

    @Transactional(readOnly = true)
    public MiniOrderContract contract(long userId, String orderNo) {
        var buyer = buyers.findActiveBuyer(userId);
        if (buyer == null || buyer.userNo() == null || buyer.userNo().isBlank()) {
            throw BizException.forbidden("当前会员不可用");
        }
        var order = orders.find(orderNo);
        if (order == null || !buyer.userNo().equals(order.userNo()) || order.clubCode() == null
                || order.settlementMode() != OrderSettlementMode.CREDIT) {
            throw unavailable();
        }
        var agreement = contracts.forBuyer(order.orderNo(), order.clubCode(), buyer.userNo());
        if (agreement == null || ("PENDING_SIGN".equals(agreement.status())
                && order.workflowStatus() != OrderWorkflowStatus.PENDING_SIGN)) {
            throw unavailable();
        }
        if (order.creditDays() != null && order.creditDays() != agreement.creditDays()
                || agreement.amount().compareTo(order.payableAmount()) != 0) {
            throw BizException.stateConflict("订单与合同的成交金额或账期天数不一致，请联系运营核对");
        }
        return preview(order, agreement);
    }

    private MiniOrderContract preview(OrderHead order, OrderContractView agreement) {
        // 只能从订单、签约和地址快照取值。历史未保存的姓名、品类、额度等不能拿当前档案代填。
        var values = new HashMap<String, String>();
        values.put("合同编号", agreement.contractNo());
        values.put("订单编号", order.orderNo());
        values.put("订单金额", "¥" + order.goodsAmount().toPlainString());
        values.put("应付金额", "¥" + agreement.amount().toPlainString());
        values.put("账期天数", String.valueOf(agreement.creditDays()));
        if (agreement.dueDate() != null) {
            values.put("账期到期日", agreement.dueDate().toString());
        }
        if (agreement.signedAt() != null) {
            values.put("签署时间", BEIJING.format(agreement.signedAt()));
        }
        var body = agreement.content();
        if (body.contains("{{商品明细}}") || body.contains("{{商品数量}}")) {
            var lines = orders.lines(order.id()).stream().filter(row -> "SALE".equals(row.itemKind())).toList();
            if (!lines.isEmpty()) {
                values.put("商品数量", String.valueOf(lines.stream().mapToLong(OrderReadLine::quantity).sum()));
                values.put("商品明细", lines.stream().map(line -> line.productName() + " × " + line.quantity())
                        .collect(Collectors.joining("；")));
            }
        }
        if (body.contains("{{收货地址}}") || body.contains("{{联系电话}}")) {
            var address = orders.address(order.id());
            if (address != null) {
                values.put("收货地址", address.detailAddress());
                if (address.receiverPhone() != null) {
                    String phone = address.receiverPhone();
                    values.put("联系电话", phone.matches("[0-9]{11}")
                            ? phone.substring(0, 3) + "****" + phone.substring(7) : "****");
                }
            }
        }
        var missing = new LinkedHashSet<String>();
        String content = VARIABLE.matcher(body).replaceAll(match -> {
            var value = values.get(match.group(1));
            if (value == null || value.isBlank()) {
                missing.add(match.group(1));
                return Matcher.quoteReplacement(match.group());
            }
            return Matcher.quoteReplacement(value);
        });
        return new MiniOrderContract(order.orderNo(), agreement.contractNo(), order.clubCode(),
                agreement.templateCode(), agreement.versionNo(), agreement.title(), content, List.copyOf(missing),
                agreement.status(), agreement.creditDays(), agreement.dueDate(), agreement.amount(),
                order.createdAt().toInstant(ZoneOffset.UTC), agreement.signedAt(),
                files.signedContract(agreement.status(), agreement.signedPdfKey()));
    }

    private static BizException unavailable() {
        return BizException.notFound("订单合同不存在或无权查看");
    }
}
