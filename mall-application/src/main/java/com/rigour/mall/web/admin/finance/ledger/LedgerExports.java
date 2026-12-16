package com.rigour.mall.web.admin.finance.ledger;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.finance.ledger.LedgerFilter;
import com.rigour.mall.usecase.finance.ledger.LedgerQueries;
import com.rigour.mall.web.admin.ExcelExport;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 逐批写入同一工作簿，整次导出复用字典，保留账款实际金额的小数精度。 */
@Component
class LedgerExports {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));
    private final LedgerQueries queries;
    private final StaffPlatform staff;
    private final SystemDictionaries dictionaries;

    LedgerExports(LedgerQueries queries, StaffPlatform staff, SystemDictionaries dictionaries) {
        this.queries = queries;
        this.staff = staff;
        this.dictionaries = dictionaries;
    }

    void receivables(Actor actor, LedgerFilter filter, HttpServletResponse response) throws IOException {
        var labels = labels(List.of("finance_receivable_status", "trade_order_pay_mode"));
        try (var book = new ExcelExport("账款编号", "订单编号", "俱乐部", "下单用户", "支付方式", "应收金额",
                "已收金额", "未收金额", "账期到期日", "逾期天数", "收款状态", "付款时间（北京时间）")) {
            long count = queries.exportReceivables(actor, filter, row -> book.row(
                    row.receivableNo(), row.orderNo(), row.clubName(), row.buyerName(),
                    label(labels, "trade_order_pay_mode", row.payMode()), row.amount().toPlainString(),
                    row.paidAmount().toPlainString(), row.unpaidAmount().toPlainString(),
                    row.dueDate() == null ? null : row.dueDate().toString(), Integer.toString(row.overdueDays()),
                    label(labels, "finance_receivable_status", row.status().name()),
                    row.confirmedAt() == null ? null : TIME.format(row.confirmedAt())));
            response.setHeader("X-Export-Count", Long.toString(count));
            book.write(response, "receivables.xlsx");
            staff.record(actor, "订单账款", "导出应收台账", "共 " + count + " 笔", true);
        }
    }

    void payables(Actor actor, LedgerFilter filter, HttpServletResponse response) throws IOException {
        var labels = labels(List.of("finance_payable_status", "settlement_mode", "tax_rate", "invoice_type", "finance_invoice_status"));
        try (var book = new ExcelExport("账款编号", "采购验收单号", "供应商", "采购商品", "应付金额", "已付金额", "未付金额",
                "结算方式", "付款到期日", "税率", "付款状态", "进项发票类型", "发票状态")) {
            long count = queries.exportPayables(actor, filter, row -> book.row(row.payableNo(), row.purchaseNo(),
                    row.supplierName(), row.goods(), row.amount().toPlainString(), row.paidAmount().toPlainString(),
                    row.unpaidAmount().toPlainString(), label(labels, "settlement_mode", row.settlementMode()),
                    row.dueDate() == null ? null : row.dueDate().toString(), label(labels, "tax_rate", row.taxRate()),
                    label(labels, "finance_payable_status", row.status().name()), label(labels, "invoice_type", row.invoiceType()),
                    label(labels, "finance_invoice_status", row.invoiceStatus().name())));
            response.setHeader("X-Export-Count", Long.toString(count));
            book.write(response, "payables.xlsx");
            staff.record(actor, "供应商账款", "导出应付台账", "共 " + count + " 笔", true);
        }
    }

    private Map<String, Map<String, String>> labels(List<String> codes) {
        Map<String, Map<String, String>> names = new HashMap<>();
        dictionaries.options(codes, true).forEach((code, values) -> names.put(code, values.stream()
                .collect(Collectors.toMap(DictOption::code, DictOption::label))));
        return names;
    }

    private static String label(Map<String, Map<String, String>> names, String group, String code) {
        return code == null ? null : names.get(group).getOrDefault(code, code);
    }
}
