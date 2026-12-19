package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.trade.api.OrderHead;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.TradeOrderReads;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 用已授权订单的成交快照展开正文，未留存的变量保持原样。 */
public record AgreementContent(String text, List<String> missing) {
    private static final Pattern VARIABLE = Pattern.compile("[{][{]([^{}]+)[}][}]");
    private static final DateTimeFormatter BEIJING = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));

    static AgreementContent render(TradeOrderReads orders, OrderHead order, OrderContractView agreement) {
        if (agreement.signedSnapshot()) return new AgreementContent(agreement.content(), List.of());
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
        return expand(body, values);
    }

    /** 新订单在报价时即冻结待签正文。未来回执及未提供的物流策略不可写入该阶段的合同。 */
    static List<String> unavailableAtCheckout(String content) {
        return VARIABLE.matcher(content).results().map(m -> m.group(1))
                .filter(List.of("签署时间", "签收时间", "自动签收小时")::contains).distinct().toList();
    }

    /** 仅做纯文本单次展开。报价和历史快照各自提供有据可查的变量。 */
    public static AgreementContent expand(String body, java.util.Map<String, String> values) {
        var missing = new LinkedHashSet<String>();
        String content = VARIABLE.matcher(body).replaceAll(match -> {
            var value = values.get(match.group(1));
            if (value == null || value.isBlank()) {
                missing.add(match.group(1));
                return Matcher.quoteReplacement(match.group());
            }
            return Matcher.quoteReplacement(value);
        });
        return new AgreementContent(content, List.copyOf(missing));
    }
}
