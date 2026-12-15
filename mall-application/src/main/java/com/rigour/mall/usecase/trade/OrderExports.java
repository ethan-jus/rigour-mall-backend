package com.rigour.mall.usecase.trade;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import com.rigour.mall.usecase.trade.view.OrderItemView;
import com.rigour.mall.usecase.trade.view.OrderListRow;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

/** 按列表实际筛选或单笔成交明细导出 Excel。 */
@Service
public class OrderExports {
    private static final int MAX_SHEET_ROW = SpreadsheetVersion.EXCEL2007.getLastRowIndex();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));
    private static final List<String> ORDER_HEADERS = List.of("订单编号", "下单时间（北京时间）", "俱乐部", "下单人",
            "首件商品", "商品数（基础件）", "支付方式", "商品原额", "应付金额", "发货仓", "订单状态", "支付状态",
            "发票状态", "账期到期日");
    private static final List<String> ITEM_HEADERS = List.of("订单编号", "商品名称", "品类", "SKU编码", "成交规格",
            "类型", "单价", "订购数量（基础件）", "单位", "优惠金额", "应付小计", "发货仓", "商品状态");

    private final ManageOrderQueries orders;

    private final SystemDictionaries dictionaries;

    OrderExports(ManageOrderQueries orders, SystemDictionaries dictionaries) {
        this.dictionaries = dictionaries;
        this.orders = orders;
    }

    /** 每批查询各自结束事务，工作簿写出不占用交易连接。 */
    public OrderExportFile prepare(Actor actor, OrderListCriteria criteria, String orderNo) throws IOException {
        AdminOrderPermissions.require(actor, AdminOrderPermissions.EXPORT);
        var workbook = new SXSSFWorkbook(100);
        workbook.setCompressTempFiles(true);
        try {
            var money = workbook.createCellStyle();
            money.setDataFormat(workbook.createDataFormat().getFormat("0.00"));
            // 整个工作簿共用一次字典读取，分页导出时标签保持一致。
            var labels = dictionaries.orderLabels();
            long count = orderNo == null ? list(workbook, money, actor, criteria, labels)
                    : detail(workbook, money, actor, orderNo, labels);
            return new OrderExportFile(workbook, count);
        } catch (RuntimeException | Error failure) {
            try (workbook) {
                throw failure;
            }
        }
    }

    private long list(SXSSFWorkbook workbook, CellStyle money, Actor actor, OrderListCriteria criteria,
                      Map<String, Map<String, String>> labels) {
        var filters = orders.filters(criteria);
        Sheet sheet = sheet(workbook, "订单", ORDER_HEADERS);
        int sheetNo = 1;
        int index = 1;
        long total = 0;
        LocalDateTime before = null;
        long beforeId = 0;
        OrderExportBatch batch;
        do {
            batch = orders.exportBatch(actor, filters, before, beforeId);
            before = batch.before();
            beforeId = batch.beforeId();
            for (var row : batch.rows()) {
                if (index > MAX_SHEET_ROW) {
                    sheet = sheet(workbook, "订单" + ++sheetNo, ORDER_HEADERS);
                    index = 1;
                }
                listed(sheet.createRow(index++), row, money, labels);
                total++;
            }
        } while (batch.hasMore());
        return total;
    }

    private long detail(SXSSFWorkbook workbook, CellStyle money, Actor actor, String number,
                        Map<String, Map<String, String>> labels) {
        var detail = orders.detail(actor, number, null);
        Sheet sheet = sheet(workbook, "订单商品", ITEM_HEADERS);
        int index = 1;
        int sheets = 1;
        for (var item : detail.items()) {
            if (index > MAX_SHEET_ROW) {
                sheet = sheet(workbook, "订单商品" + ++sheets, ITEM_HEADERS);
                index = 1;
            }
            item(sheet.createRow(index++), detail.order().orderNo(), item, money, labels);
        }
        return detail.items().size();
    }

    private static Sheet sheet(SXSSFWorkbook workbook, String title, List<String> headers) {
        var sheet = workbook.createSheet(title);
        var heading = sheet.createRow(0);
        var style = workbook.createCellStyle();
        var font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        for (int col = 0; col < headers.size(); col++) {
            text(heading, col, headers.get(col));
            heading.getCell(col).setCellStyle(style);
            sheet.setColumnWidth(col, col == 0 ? 7500 : 5000);
        }
        sheet.createFreezePane(0, 1);
        return sheet;
    }

    private static void listed(Row row, OrderListRow item, CellStyle money,
                               Map<String, Map<String, String>> labels) {
        text(row, 0, item.orderNo());
        text(row, 1, time(item.createdAt()));
        text(row, 2, item.clubName());
        text(row, 3, item.buyerName());
        text(row, 4, item.goods().productName());
        row.createCell(5).setCellValue(item.goods().quantity());
        text(row, 6, label(labels, "trade_order_pay_mode", item.settlementMode()));
        amount(row, 7, item.goodsAmount(), money);
        amount(row, 8, item.payableAmount(), money);
        text(row, 9, String.join("、", item.warehouseNames()));
        text(row, 10, label(labels, "trade_order_status", item.displayStatus()));
        text(row, 11, label(labels, "trade_order_payment_status", item.paymentStatus()));
        text(row, 12, switch (item.invoiceStatus()) {
            case "ISSUED" -> "已开票";
            case "PENDING" -> "开票中";
            case "BLOCKED" -> "暂缓开票";
            default -> "未申请";
        });
        text(row, 13, item.dueDate() == null ? null : item.dueDate().toString());
    }

    private static void item(Row row, String number, OrderItemView item, CellStyle money,
                             Map<String, Map<String, String>> labels) {
        text(row, 0, number);
        text(row, 1, item.productName());
        text(row, 2, item.categoryName());
        text(row, 3, item.skuCode());
        text(row, 4, item.skuSpec());
        text(row, 5, "GIFT".equals(item.itemKind()) ? "赠品" : "销售商品");
        amount(row, 6, item.unitPrice(), money);
        row.createCell(7).setCellValue(item.quantity());
        text(row, 8, item.saleUnitName());
        amount(row, 9, item.discountAmount(), money);
        amount(row, 10, item.subtotal(), money);
        text(row, 11, String.join("、", item.warehouseNames()));
        text(row, 12, label(labels, "trade_order_item_status",
                item.itemStatus() == null ? null : item.itemStatus().name()));
    }

    private static String label(Map<String, Map<String, String>> labels, String dictionary, String code) {
        return code == null ? "—" : labels.get(dictionary).getOrDefault(code, "—");
    }

    private static String time(Instant dateTime) {
        return dateTime == null ? null : TIME.format(dateTime);
    }

    private static void text(Row row, int col, String value) {
        row.createCell(col).setCellValue(value == null ? "" : value);
    }

    private static void amount(Row row, int col, BigDecimal value, CellStyle money) {
        var cell = row.createCell(col);
        if (value != null) {
            if (value.precision() > 15) {
                cell.setCellValue(value.toPlainString());
            } else {
                cell.setCellValue(value.doubleValue());
                cell.setCellStyle(money);
            }
        }
    }
}
