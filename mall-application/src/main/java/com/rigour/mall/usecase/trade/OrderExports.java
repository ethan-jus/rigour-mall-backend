package com.rigour.mall.usecase.trade;

import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.trade.view.OrderGoods;
import com.rigour.mall.usecase.trade.view.OrderListRow;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

/** 按列表实际筛选或单笔成交明细导出 Excel。 */
@Service
public class OrderExports {
    private static final int MAX_SHEET_ROW = SpreadsheetVersion.EXCEL2007.getLastRowIndex();
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final List<String> ORDER_HEADERS = List.of("订单编号", "下单俱乐部", "下单用户", "商品明细",
            "订单金额", "折扣", "应付金额", "发货仓", "订单状态", "支付方式", "支付状态", "发票", "账期预警");
    private static final List<String> ITEM_HEADERS = List.of("订单编号", "商品名称", "商品编码", "SKU", "规格",
            "品类", "供应商", "单价", "数量", "折扣", "小计", "发货仓");

    private final ManageOrderQueries orders;
    private final SystemDictionaries dictionaries;
    private final PaymentTerms terms;

    OrderExports(ManageOrderQueries orders, SystemDictionaries dictionaries, PaymentTerms terms) {
        this.orders = orders;
        this.dictionaries = dictionaries;
        this.terms = terms;
    }

    /** 每批查询各自结束事务，工作簿写出不占用交易连接。 */
    public OrderExportFile prepare(Actor actor, OrderListCriteria criteria, String orderNo) throws IOException {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.EXPORT);
        var workbook = new SXSSFWorkbook(100);
        workbook.setCompressTempFiles(true);
        try {
            var styles = new Styles(workbook.getXSSFWorkbook());
            var labels = dictionaries.orderLabels();
            long count = orderNo == null ? list(workbook, styles, actor, criteria, labels)
                    : detail(workbook, styles, actor, orderNo, labels);
            return new OrderExportFile(workbook, count);
        } catch (RuntimeException | Error failure) {
            try (workbook) {
                throw failure;
            }
        }
    }

    private long list(SXSSFWorkbook workbook, Styles styles, Actor actor, OrderListCriteria criteria,
                      Map<String, Map<String, String>> labels) {
        var filters = orders.filters(criteria);
        // 跨批次、跨午夜写出同一份文件时，预警计算沿用同一个北京时间日期和风控口径。
        LocalDate today = LocalDate.now(BEIJING);
        var policy = terms.read();
        String name = "订单列表-" + today;
        int sheetNo = 1;
        Sheet sheet = sheet(workbook, styles, name, sheetNo, ORDER_HEADERS);
        int index = 1;
        long total = 0;
        LocalDateTime before = null;
        long beforeId = 0;
        OrderExportBatch batch;
        do {
            batch = orders.exportBatch(actor, filters, criteria.afterSalePendingReview(), before, beforeId);
            before = batch.before();
            beforeId = batch.beforeId();
            for (var item : batch.rows()) {
                if (index > MAX_SHEET_ROW) {
                    sheet = sheet(workbook, styles, name, ++sheetNo, ORDER_HEADERS);
                    index = 1;
                }
                Row row = dataRow(sheet, index++, styles, ORDER_HEADERS.size());
                text(row, 0, item.orderNo());
                text(row, 1, item.clubName());
                text(row, 2, item.buyerName());
                text(row, 3, goodsLabel(item.goods()));
                amount(row, 4, item.goodsAmount(), styles.money);
                discount(row, 5, item.discountRateBps(), styles, labels);
                amount(row, 6, item.payableAmount(), styles.money);
                text(row, 7, warehouses(item.warehouseNames()));
                text(row, 8, label(labels, "trade_order_status", item.displayStatus()));
                text(row, 9, label(labels, "trade_order_pay_mode", item.settlementMode()));
                text(row, 10, label(labels, "trade_order_payment_status", item.paymentStatus()));
                text(row, 11, label(labels, "finance_invoice_status", item.invoiceStatus().name()));
                text(row, 12, warning(item, today, policy.risk(), policy.remindDays(), labels));
                total++;
            }
        } while (batch.hasMore());
        return total;
    }

    private long detail(SXSSFWorkbook workbook, Styles styles, Actor actor, String number,
                        Map<String, Map<String, String>> labels) {
        var detail = orders.detail(actor, number, null);
        String name = "订单明细-" + detail.order().orderNo();
        int sheetNo = 1;
        Sheet sheet = sheet(workbook, styles, name, sheetNo, ITEM_HEADERS);
        int index = 1;
        for (var item : detail.items()) {
            if (index > MAX_SHEET_ROW) {
                sheet = sheet(workbook, styles, name, ++sheetNo, ITEM_HEADERS);
                index = 1;
            }
            Row row = dataRow(sheet, index++, styles, ITEM_HEADERS.size());
            boolean gift = "GIFT".equals(item.itemKind());
            text(row, 0, detail.order().orderNo());
            text(row, 1, gift ? "【" + label(labels, "trade_order_item_kind", "GIFT") + "】" + item.productName()
                    : item.productName());
            text(row, 2, item.productCode());
            text(row, 3, item.skuCode());
            text(row, 4, item.skuSpec());
            text(row, 5, item.categoryName());
            text(row, 6, String.join("、", item.supplierNames()));
            // 数量与单价均取基础单位快照。单位写入数字格式，保留可求和的数量。
            amount(row, 7, item.unitPrice(), styles.price);
            row.getCell(8).setCellValue(item.quantity());
            row.getCell(8).setCellStyle(styles.quantity(item.saleUnitName()));
            if (!gift) discount(row, 9, item.discountRateBps(), styles, labels);
            amount(row, 10, item.subtotal(), styles.money);
            text(row, 11, warehouses(item.warehouseNames()));
        }
        if (index > MAX_SHEET_ROW) {
            sheet = sheet(workbook, styles, name, ++sheetNo, ITEM_HEADERS);
            index = 1;
        }
        // 应付取已保存的本单金额（含运费），不重新分摊或用商品行相加。合计行不计入明细条数。
        Row total = dataRow(sheet, index, styles, ITEM_HEADERS.size());
        text(total, 0, "合计（应付）");
        amount(total, 10, detail.amounts().payableAmount(), styles.money);
        return detail.items().size();
    }

    static String goodsLabel(OrderGoods goods) {
        if (goods.lineCount() <= 1) return goods.productName();
        return goods.productName() + " 等 " + goods.lineCount() + " 项";
    }

    static String warning(OrderListRow item, LocalDate today, AccountSettings.Risk risk, int remindDays,
                          Map<String, Map<String, String>> labels) {
        if (!"CREDIT".equals(item.settlementMode()) || item.creditDays() == null || item.creditDays() <= 0
                || !"RELEASED".equals(item.paymentStage()) || "CANCELED".equals(item.paymentStatus())) return "—";
        // 原支付状态另行保留。凭据异常时不据此推断已结清、逾期天数或催收级别。
        if (item.paymentWarning() != null || item.dueDate() == null) return "—";
        LocalDate due = item.dueDate();
        String prefix = due + " 到期 · ";
        if ("PAID".equals(item.paymentStatus())) return prefix + label(labels, "trade_credit_due_status", "SETTLED");
        long overdue = ChronoUnit.DAYS.between(due, today);
        long elapsed = "AGING".equals(risk.basis())
                ? ChronoUnit.DAYS.between(item.createdAt().atZone(BEIJING).toLocalDate(), today) : overdue;
        // 到期提醒与内部风控可同时成立，不能让账龄或法务阶段覆盖本单提醒。
        String timing;
        if (overdue > 0) timing = label(labels, "trade_credit_due_status", "OVERDUE") + " " + overdue + " 天";
        else if (overdue == 0) timing = remindDays > 0 ? "到期提醒 今日到期" : "今日到期";
        else timing = (-overdue <= remindDays ? "到期提醒" : label(labels, "trade_credit_due_status", "NOT_DUE"))
                + " 剩 " + -overdue + " 天";
        String riskStage = null;
        if (overdue >= 90) riskStage = "LEGAL_REVIEW";
        else if (elapsed >= risk.stageTwoDays()) riskStage = "CONTROL";
        else if (elapsed >= risk.stageOneDays()) riskStage = "FOLLOW_UP";
        return prefix + timing + (riskStage == null ? "" : " · 内部风控 · " + label(labels, "trade_credit_due_status", riskStage));
    }

    private static String warehouses(List<String> names) {
        return names.isEmpty() ? "-" : String.join("、", names);
    }

    private static void discount(Row row, int col, Integer rate, Styles styles,
                                 Map<String, Map<String, String>> labels) {
        if (rate == null) return;
        if (rate == 10000) {
            text(row, col, label(labels, "trade_order_discount_source", "NONE"));
        } else {
            amount(row, col, BigDecimal.valueOf(rate, 3), styles.discount);
        }
    }

    private static Sheet sheet(SXSSFWorkbook workbook, Styles styles, String title, int number, List<String> headers) {
        String base = WorkbookUtil.createSafeSheetName(title, '_');
        base = base.substring(0, Math.min(28, base.length()));
        var sheet = workbook.createSheet(number == 1 ? base : base + "-" + number);
        var heading = sheet.createRow(0);
        heading.setHeightInPoints(18);
        for (int column = 0; column < headers.size(); column++) {
            String header = headers.get(column);
            var cell = heading.createCell(column);
            cell.setCellValue(header);
            cell.setCellStyle(styles.header);
            int width = switch (header) {
                case "账期预警" -> 48;
                case "订单编号", "商品名称", "商品明细", "供应商", "发货仓", "下单俱乐部" -> 32;
                case "下单用户", "商品编码", "SKU", "规格", "品类" -> 24;
                default -> 16;
            };
            sheet.setColumnWidth(column, width * 256);
        }
        sheet.createFreezePane(0, 1);
        return sheet;
    }

    private static Row dataRow(Sheet sheet, int index, Styles styles, int columns) {
        var row = sheet.createRow(index);
        for (int col = 0; col < columns; col++) {
            row.createCell(col).setCellStyle(styles.text);
        }
        return row;
    }

    private static String label(Map<String, Map<String, String>> labels, String dictionary, String code) {
        return code == null ? "—" : labels.get(dictionary).getOrDefault(code, "—");
    }

    private static void text(Row row, int col, String value) {
        row.getCell(col).setCellValue(value == null ? "" : value);
    }

    private static void amount(Row row, int col, BigDecimal value, CellStyle style) {
        if (value == null) return;
        var cell = row.getCell(col);
        if (value.precision() > 15) {
            cell.setCellValue(value.toPlainString());
        } else {
            cell.setCellValue(value.doubleValue());
            cell.setCellStyle(style);
        }
    }

    /** 一个工作簿复用同一套样式，不为每条订单重复分配。 */
    private static final class Styles {
        private final XSSFWorkbook workbook;
        private final CellStyle header;
        private final CellStyle text;
        private final CellStyle money;
        private final CellStyle price;
        private final CellStyle discount;
        private final Map<String, CellStyle> quantities = new HashMap<>();

        Styles(XSSFWorkbook workbook) {
            this.workbook = workbook;
            var heading = workbook.createCellStyle();
            var font = workbook.createFont();
            font.setBold(true);
            font.setColor(new XSSFColor(HexFormat.of().parseHex("3B2A6B")));
            heading.setFont(font);
            heading.setFillForegroundColor(new XSSFColor(HexFormat.of().parseHex("EFE9FF")));
            heading.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            heading.setAlignment(HorizontalAlignment.CENTER);
            borders(heading);
            header = heading;
            text = workbook.createCellStyle();
            text.setWrapText(true);
            borders(text);
            money = number("0.00");
            price = number("0.00##");
            discount = number("0.0##\" 折\"");
        }

        private static void borders(CellStyle style) {
            style.setVerticalAlignment(VerticalAlignment.CENTER);
            style.setBorderTop(BorderStyle.THIN);
            style.setBorderBottom(BorderStyle.THIN);
            style.setBorderLeft(BorderStyle.THIN);
            style.setBorderRight(BorderStyle.THIN);
        }

        private CellStyle number(String format) {
            var style = workbook.createCellStyle();
            borders(style);
            style.setDataFormat(workbook.createDataFormat().getFormat(format));
            return style;
        }

        CellStyle quantity(String unit) {
            if (unit == null || unit.isBlank()) return text;
            return quantities.computeIfAbsent(unit, key -> number("0\" " + key.replace("\"", "\"\"") + "\""));
        }
    }
}
