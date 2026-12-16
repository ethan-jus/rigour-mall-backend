package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.StockPlans.Item;
import com.rigour.mall.supply.api.StockPlans.PlanSummary;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import com.rigour.mall.web.admin.CsvExport;
import com.rigour.mall.web.admin.ExcelExport;
import com.rigour.mall.web.admin.supply.StockPlanController.Search;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "备货计划与到货验收")
@RestController
@RequestMapping("/api/admin/v1")
@ApiResponse(responseCode = "403", description = "无导出权限")
@ApiResponse(responseCode = "404", description = "单据不存在或超出授权范围")
class StockPlanExportController {
    private static final String XLSX = ExcelExport.MIME;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"));
    private static final Map<String, String> STATES = Map.of(
            "DRAFT", "草稿", "PENDING_REVIEW", "待审批", "APPROVED", "已批准", "REJECTED", "已驳回",
            "CLOSED", "已关闭", "WAITING", "待发货", "SHIPPED", "待验收", "PARTIAL", "部分到货", "COMPLETED", "已到齐");

    private final StockPlanWorkflow workflow;
    private final StaffPlatform staff;

    StockPlanExportController(StockPlanWorkflow workflow, StaffPlatform staff) {
        this.workflow = workflow;
        this.staff = staff;
    }

    @Operation(summary = "按备货列表筛选导出全部匹配计划，忽略分页，按独立授权裁剪明细后汇总")
    @ApiResponse(responseCode = "200", description = "备货列表 Excel",
            content = @Content(mediaType = XLSX, schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/stock-plans/export", produces = XLSX)
    @PreAuthorize("hasAuthority('stockPlans') and hasAuthority('stockPlans.listExport')")
    void plans(@Parameter(hidden = true) @RequestAttribute Actor actor,
               @ParameterObject @ModelAttribute Search search, HttpServletResponse response) throws IOException {
        list(actor, false, search, response);
    }

    @Operation(summary = "按到货列表筛选导出授权收货仓的进度，忽略分页")
    @ApiResponse(responseCode = "200", description = "到货列表 Excel",
            content = @Content(mediaType = XLSX, schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/arrivals/export", produces = XLSX)
    @PreAuthorize("hasAuthority('arrivals') and hasAuthority('arrivals.export')")
    void arrivals(@Parameter(hidden = true) @RequestAttribute Actor actor,
                  @ParameterObject @ModelAttribute Search search, HttpServletResponse response) throws IOException {
        list(actor, true, search, response);
    }

    private void list(Actor actor, boolean arrivals, Search search, HttpServletResponse response) throws IOException {
        // 首批查询在写响应头前完成。后续按主键向前翻页，不让网络写入占用数据库事务。
        var rows = workflow.exportBatch(actor, arrivals, search.filter(), null);
        String file = arrivals ? "arrivals.xlsx" : "stock-plans.xlsx";
        int count = 0;
        try (var out = new ExcelExport("计划单号", "月份", "申请人", "申请时间", "审批状态",
                "首项商品", "商品项数", "首项品类", "品类数", "首项收货仓", "收货仓数", "首项收货地址",
                "申请件数", "批准件数", "累计发货", "合格件数", "拒收件数", "待验件数", "可发件数",
                "最早期望到货日", "最晚期望到货日", "最近发货批次", "物流公司", "物流单号", "最近验收时间", "到货进度",
                "备货类型", "来源订单号", "来源类型", "来源行号", "订单行当前缺口")) {
            while (!rows.isEmpty()) {
                for (var row : rows) {
                    out.row(row.planNo(), row.planMonth(), row.applicantName(), time(row.submittedAt()),
                            STATES.get(row.status()), row.productName(), Integer.toString(row.itemCount()),
                            row.categoryName(), Integer.toString(row.categoryCount()), row.receivingWarehouseName(),
                            Integer.toString(row.warehouseCount()), row.receivingAddress(),
                            Long.toString(row.requestedQty()), Long.toString(row.approvedQty()),
                            Long.toString(row.shippedQty()), Long.toString(row.qualifiedQty()),
                            Long.toString(row.rejectedQty()), Long.toString(row.pendingQty()),
                            Long.toString(row.remainingQty()),
                            Objects.toString(row.expectedFrom(), ""), Objects.toString(row.expectedTo(), ""),
                            row.deliveryNo(), row.carrierName(), row.trackingNo(), time(row.inspectedAt()),
                            "APPROVED".equals(row.status()) ? STATES.get(row.progress()) : "",
                            planType(row), row.sourceOrderNo(), row.sourceItemKind(), row.sourceLineId(),
                            Objects.toString(row.sourceShortageQty(), ""));
                }
                count += rows.size();
                rows = workflow.exportBatch(actor, arrivals, search.filter(), Long.valueOf(rows.getLast().id()));
            }
            out.write(response, file);
        }
        staff.record(actor, arrivals ? "到货情况" : "备货计划", "导出列表", count + " 条", true);
    }

    private static String time(Instant instant) {
        return instant == null ? "" : TIME.format(instant);
    }

    @Operation(summary = "下载可审批的待审计划，按实际收货仓授权，支持全单、品类或单行")
    @ApiResponse(responseCode = "200", description = "待审批需求 Excel",
            content = @Content(mediaType = XLSX, schema = @Schema(type = "string", format = "binary")))
    @GetMapping(value = "/stock-plans/{id}/review-export", produces = XLSX)
    @PreAuthorize("hasAuthority('stockPlans.review') and hasAuthority('stockPlans.reviewExport')")
    void review(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
                @RequestParam(required = false) Long itemId, @RequestParam(required = false) String categoryName,
                HttpServletResponse response) throws IOException {
        detail(actor, id, itemId, categoryName, true, true, response);
    }

    @Operation(summary = "导出批准需求，可按品类或明细筛选。format=xlsx 下载 Excel，缺省为 CSV")
    @ApiResponse(responseCode = "200", description = "批准需求文件", content = {
            @Content(mediaType = XLSX, schema = @Schema(type = "string", format = "binary")),
            @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary"))})
    @GetMapping(value = "/stock-plans/{id}/export", produces = {"text/csv", XLSX})
    @PreAuthorize("hasAuthority('stockPlans.purchase') and hasAuthority('stockPlans.export')")
    void approved(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
                  @RequestParam(required = false) Long itemId, @RequestParam(required = false) String categoryName,
                  @RequestParam(defaultValue = "csv") String format, HttpServletResponse response) throws IOException {
        if (!"csv".equals(format) && !"xlsx".equals(format)) {
            throw BizException.badRequest("请选择 CSV 或 Excel 格式");
        }
        detail(actor, id, itemId, categoryName, false, "xlsx".equals(format), response);
    }

    private void detail(Actor actor, long id, Long itemId, String category, boolean review, boolean excel,
                        HttpServletResponse response) throws IOException {
        var detail = review ? workflow.reviewExport(actor, id) : workflow.export(actor, id);
        var rows = detail.items().stream()
                .filter(item -> review ? item.reviewExportable() : item.exportable())
                .filter(item -> itemId == null || item.id().equals(itemId.toString()))
                .filter(item -> category == null || category.equals(item.categoryName())).toList();
        if (rows.isEmpty()) {
            throw BizException.notFound("未找到可导出的备货明细");
        }
        var plan = detail.plan();
        String[] headers = {"计划单号", "计划月份", "申请人", "商品编码", "商品名称", "SKU编码", "规格",
                "品类", "单位", "原始数量", "每箱件数", review ? "申请件数" : "批准件数", "期望到货日",
                "实际收货仓", "收货地址", "已发件数", "合格件数", "拒收件数", "待验件数", "可发件数",
                "备货类型", "来源订单号", "来源类型", "来源行号", "订单行当前缺口"};
        boolean success = true;
        if (excel) {
            try (var out = new ExcelExport(headers)) {
                for (var item : rows) {
                    out.row(fields(plan, item, review));
                }
                out.write(response, plan.planNo() + (review ? "-review.xlsx" : ".xlsx"));
            }
        } else {
            var csv = new CsvExport(response, plan.planNo() + ".csv", headers);
            for (var item : rows) {
                csv.row(fields(plan, item, false));
            }
            success = !response.getWriter().checkError();
        }
        staff.record(actor, "备货计划", review ? "下载待审批需求" : "导出批准需求", plan.planNo(), success);
    }

    private static String planType(PlanSummary plan) {
        if (plan.sourceCancelled()) {
            return "订单加急（原单已撤）";
        }
        return plan.sourceOrderNo() == null ? "月度备货" : "订单加急";
    }

    private static String[] fields(PlanSummary plan, Item item, boolean review) {
        return new String[]{plan.planNo(), plan.planMonth(), plan.applicantName(), item.productCode(),
                item.productName(), item.skuCode(), item.specSummary(), item.categoryName(),
                "BOX".equals(item.unitMode()) ? "箱" : "件", Integer.toString(item.inputQty()),
                Integer.toString(item.packQty()), Integer.toString(review ? item.requestedQty() : item.approvedQty()),
                Objects.toString(item.expectedOn(), ""), item.receivingWarehouseName(), item.receivingAddress(),
                Long.toString(item.shippedQty()), Integer.toString(item.qualifiedQty()),
                Long.toString(item.rejectedQty()), Integer.toString(item.pendingQty()),
                Integer.toString(item.remainingQty()), planType(plan), plan.sourceOrderNo(), plan.sourceItemKind(),
                plan.sourceLineId(), Objects.toString(plan.sourceShortageQty(), "")};
    }
}
