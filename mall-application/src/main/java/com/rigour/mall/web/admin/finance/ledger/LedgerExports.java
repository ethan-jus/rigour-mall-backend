package com.rigour.mall.web.admin.finance.ledger;

import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.DictOption;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.finance.TaxRateCount;
import com.rigour.mall.usecase.finance.ledger.LedgerFilter;
import com.rigour.mall.usecase.finance.ledger.LedgerQueries;
import com.rigour.mall.usecase.finance.ledger.PayableRow;
import com.rigour.mall.web.admin.ExcelExport;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 逐批写入同一工作簿，整次导出复用字典，保留账款实际金额的小数精度。 */
@Component
class LedgerExports {
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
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
                "已收金额", "未收金额", "账期到期日", "逾期天数", "收款状态", "付款时间")) {
            book.widths(27, 27, 38, 34, 16, 22, 22, 22, 17, 14, 16, 27);
            long count = queries.exportReceivables(actor, filter, row -> book.dataRow(
                    row.receivableNo(), row.orderNo(), row.clubName(), row.buyerName(),
                    label(labels, "trade_order_pay_mode", row.payMode()), row.amount(),
                    row.paidAmount(), row.unpaidAmount(),
                    row.dueDate(), row.overdueDays(),
                    label(labels, "finance_receivable_status", row.status().name()),
                    row.confirmedAt() == null ? null : row.confirmedAt().atZone(BEIJING).toLocalDateTime()));
            response.setHeader("X-Export-Count", Long.toString(count));
            book.write(response, "receivables.xlsx");
            staff.record(actor, "订单账款", "导出应收台账", "共 " + count + " 笔", true);
        }
    }

    void payables(Actor actor, LedgerFilter filter, HttpServletResponse response) throws IOException {
        var labels = labels(List.of("finance_payable_status", "settlement_mode", "tax_rate"));
        try (var book = new ExcelExport("账款编号", "供应商", "采购商品", "应付金额", "已付金额", "未付金额",
                "结算方式", "付款到期日", "税率", "付款状态")) {
            book.widths(27, 38, 44, 22, 22, 22, 23, 17, 14, 16);
            long count = queries.exportPayables(actor, filter, row -> book.dataRow(
                    row.payableNo(), supplierLabel(row), row.goods(), row.amount(), row.paidAmount(),
                    row.unpaidAmount(), label(labels, "settlement_mode", row.settlementMode()),
                    row.dueDate(), ExcelExport.percent(TaxRateCount.display(label(labels, "tax_rate", row.taxRate()))),
                    label(labels, "finance_payable_status", row.status().name())));
            response.setHeader("X-Export-Count", Long.toString(count));
            book.write(response, "payables.xlsx");
            staff.record(actor, "供应商账款", "导出应付台账", "共 " + count + " 笔", true);
        }
    }

    private static String supplierLabel(PayableRow row) {
        if (row.supplierShortName() != null && !row.supplierShortName().isBlank()) return row.supplierShortName();
        if (row.supplierName() != null && !row.supplierName().isBlank()) return row.supplierName();
        return row.supplierCode();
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
