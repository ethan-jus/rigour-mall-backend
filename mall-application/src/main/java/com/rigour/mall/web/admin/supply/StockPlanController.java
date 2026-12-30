package com.rigour.mall.web.admin.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.StockPlans;
import com.rigour.mall.usecase.supply.StockPlanWorkflow;
import com.rigour.mall.usecase.supply.StockPlanWorkflow.Form;
import com.rigour.mall.usecase.supply.StockPlanWorkflow.Input;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "备货计划与到货验收")
@RestController
@RequestMapping("/api/admin/v1")
@ApiResponse(responseCode = "400", description = "请求参数不合法")
@ApiResponse(responseCode = "403", description = "无操作权限或申请人自审")
@ApiResponse(responseCode = "404", description = "不存在或超出授权仓范围")
@ApiResponse(responseCode = "409", description = "版本、状态、数量冲突或请求号已使用")
class StockPlanController {
    private static final String ID = "[1-9][0-9]{0,18}";
    private static final String KEY = "[a-zA-Z0-9._:-]{1,64}";
    private static final String MONTH = "[1-9][0-9]{3}-(0[1-9]|1[0-2])";

    @Schema(name = "StockPlanCreated", description = "新建资源标识")
    record Created(String id) {
        Created(long id) {
            this(Long.toString(id));
        }
    }

    @Schema(name = "StockPlanFilters", description = "按可见商品、计划编号、申请人、实际收货仓及状态筛选")
    record Search(String keyword, String planMonth,
                  @Schema(description = "按实际收货仓定位明细及发货、验收操作，计划汇总仍计全部授权行") Long warehouseId,
                  @Schema(allowableValues = {"DRAFT", "PENDING_REVIEW", "REJECTED", "APPROVED", "CLOSED"}) String status,
                  @Schema(allowableValues = {"WAITING", "SHIPPED", "PARTIAL", "COMPLETED"}) String progress,
                  @Schema(allowableValues = {"MONTHLY", "URGENT"}) String source, String applicant,
                  @Schema(description = "仅查询含待验件数的计划") Boolean pendingOnly,
                  @Schema(description = "仅查询还有可发件数的计划，含首次发货及补发") Boolean remainingOnly,
                  LocalDate shippedFrom, LocalDate shippedTo,
                  @Schema(description = "验收起始日，含北京时间当日") LocalDate inspectedFrom,
                  @Schema(description = "验收截止日，含北京时间当日") LocalDate inspectedTo,
                  Integer page, Integer size) {
        StockPlans.Query filter() {
            var zone = ZoneId.of("Asia/Shanghai");
            return new StockPlans.Query(keyword, planMonth, warehouseId, status, progress, source,
                    applicant == null ? null : applicant.strip(), pendingOnly, remainingOnly, shippedFrom, shippedTo,
                    inspectedFrom == null ? null : inspectedFrom.atStartOfDay(zone).toInstant(),
                    inspectedTo == null ? null : inspectedTo.plusDays(1).atStartOfDay(zone).toInstant());
        }
    }

    @Schema(description = "按 SKU 提报，packQty 仅作过期检查，件数和快照由服务端计算")
    record PlanLine(@NotBlank @Pattern(regexp = ID) String skuId,
                    @NotBlank @Pattern(regexp = "PIECE|BOX") String unitMode,
                    @NotNull @Min(1) Integer inputQty, @Min(1) Integer packQty,
                    @NotNull LocalDate expectedOn,
                    @Pattern(regexp = ID) String receivingWarehouseId) {
        Input input() {
            return new Input(Long.parseLong(skuId), unitMode, inputQty, packQty, expectedOn,
                    receivingWarehouseId == null ? null : Long.valueOf(receivingWarehouseId));
        }
    }

    @Schema(description = "submit 为 true 时直接提交。收货地址留空使用仓库地址，缺省行仓继承表头")
    record CreatePlan(@NotBlank @Pattern(regexp = KEY) String requestKey,
                      @NotNull Boolean submit, @NotBlank @Pattern(regexp = MONTH) String planMonth,
                      @NotBlank @Pattern(regexp = ID) String warehouseId,
                      @Size(max = 512) String deliveryAddress, @Size(max = 500) String remark,
                      @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid PlanLine> items) {}

    @Schema(description = "完整替换，空备注清除旧值。驳回单必须重新提交，不能退回草稿")
    record EditPlan(@NotNull @Min(1) Long version, @NotNull Boolean submit,
                    @NotBlank @Pattern(regexp = MONTH) String planMonth,
                    @NotBlank @Pattern(regexp = ID) String warehouseId,
                    @Size(max = 512) String deliveryAddress, @Size(max = 500) String remark,
                    @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid PlanLine> items) {}

    @Schema(description = "按提交版本整单审批，驳回必填意见")
    record ReviewPlan(@NotBlank @Pattern(regexp = KEY) String requestKey, @NotNull @Min(1) Long version,
                      @NotBlank @Pattern(regexp = "APPROVED|REJECTED") String decision,
                      @Size(max = 500) String comment) {}

    record ShipLine(@NotBlank @Pattern(regexp = ID) String planItemId,
                    @NotNull @Min(1) Integer shippedQty) {}

    @Schema(description = "使用计划版本，按件登记同品类同仓发货。发货照片选填，无需采购价或实采清单")
    record Shipment(@NotBlank @Pattern(regexp = KEY) String requestKey, @NotNull @Min(1) Long version,
                    @NotBlank @Size(max = 128) String carrierName, @NotBlank @Size(max = 64) String trackingNo,
                    @Schema(description = "顺丰、中通面单电话尾号，选填，省略时使用默认联系电话", example = "0123")
                    @Pattern(regexp = "[0-9]{4}") String phoneTail,
                    @NotNull LocalDate shippedOn, @Size(max = 500) String remark,
                    @Size(max = 10) List<@NotBlank @Size(max = 36) String> photoKeys,
                    @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid ShipLine> items) {}

    record ReceiveLine(@NotBlank @Pattern(regexp = ID) String deliveryItemId,
                       @NotNull @Min(0) Integer qualifiedQty, @NotNull @Min(0) Integer rejectedQty) {}

    @Schema(description = "使用计划版本，逐行记录正数实到件数。存在拒收时必填本次验收说明")
    record InspectDelivery(@NotBlank @Pattern(regexp = KEY) String requestKey,
                           @NotNull @Min(1) Long version, @Size(max = 500) String remark,
                           @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid ReceiveLine> items) {}

    private final StockPlanWorkflow workflow;

    StockPlanController(StockPlanWorkflow workflow) {
        this.workflow = workflow;
    }

    @Operation(summary = "按姓名、商品、计划编号和状态分页查询备货计划")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/stock-plans")
    @PreAuthorize("hasAuthority('stockPlans')")
    PageResponse<StockPlans.PlanSummary> plans(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                              @ParameterObject @ModelAttribute Search search) {
        return list(actor, false, search);
    }

    @Operation(summary = "按实际收货仓分页查询已批准计划及验收进度")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/arrivals")
    @PreAuthorize("hasAuthority('arrivals')")
    PageResponse<StockPlans.PlanSummary> arrivals(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                                 @ParameterObject @ModelAttribute Search search) {
        return list(actor, true, search);
    }

    @Operation(summary = "按采购发货批次分页查询到货情况",
            description = "每批一行，待验批次优先，再按批次标识倒序。关键词仅定位批次，数量统计本批所选收货仓的全部授权行。"
                    + "按 planId 查询到货详情，再按 deliveryId 定位批次，验收权限和待验量以最新详情为准。")
    @ApiResponse(responseCode = "200", description = "收货仓范围内已批准计划的发货批次分页", useReturnTypeSchema = true)
    @GetMapping("/arrivals/batches")
    @PreAuthorize("hasAuthority('arrivals')")
    PageResponse<StockPlans.ArrivalBatch> batches(
            @Parameter(hidden = true) @RequestAttribute Actor actor,
            @Parameter(description = "模糊匹配运单号、发货批次号、计划号、商品名称、商品或规格编码，最多 128 字",
                    example = "FH202601", schema = @Schema(maxLength = 128))
            @RequestParam(required = false) String keyword,
            @Parameter(description = "实际收货仓标识，缺省查询所有授权仓", example = "1001")
            @RequestParam(required = false) Long warehouseId,
            @Parameter(description = "PENDING 有待验件，COMPLETED 已验完（含拒收），缺省全部",
                    schema = @Schema(allowableValues = {"PENDING", "COMPLETED"}))
            @RequestParam(required = false) String state,
            @Parameter(description = "页码，从 1 开始") @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "每页条数，1 至 100") @RequestParam(defaultValue = "20") int size) {
        return workflow.batches(actor, new StockPlans.BatchQuery(keyword, warehouseId, state), page, size);
    }

    private PageResponse<StockPlans.PlanSummary> list(Actor actor, boolean arrivals, Search search) {
        return workflow.list(actor, arrivals, search.filter(), search.page() == null ? 1 : search.page(),
                search.size() == null ? 20 : search.size());
    }

    @Operation(summary = "按备货列表的筛选条件及授权范围统计，忽略分页")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/stock-plans/summary")
    @PreAuthorize("hasAuthority('stockPlans')")
    StockPlans.Metrics planMetrics(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                   @ParameterObject @ModelAttribute Search search) {
        return workflow.metrics(actor, false, search.filter());
    }

    @Operation(summary = "按收货仓权限统计已批准计划，完成率按总合格件数除以总批准件数计算")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/arrivals/summary")
    @PreAuthorize("hasAuthority('arrivals')")
    StockPlans.Metrics arrivalMetrics(@Parameter(hidden = true) @RequestAttribute Actor actor,
                                      @ParameterObject @ModelAttribute Search search) {
        return workflow.metrics(actor, true, search.filter());
    }

    @Operation(summary = "读取授权需求明细、审批历史及到货记录")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/stock-plans/{id}")
    @PreAuthorize("hasAuthority('stockPlans')")
    StockPlans.Detail plan(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id) {
        return workflow.detail(actor, false, id);
    }

    @Operation(summary = "查看收货仓已授权的批次和逐次验收明细")
    @ApiResponse(responseCode = "200", description = "查询成功", useReturnTypeSchema = true)
    @GetMapping("/arrivals/{id}")
    @PreAuthorize("hasAuthority('arrivals')")
    StockPlans.Detail arrival(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id) {
        return workflow.detail(actor, true, id);
    }

    @Operation(summary = "保存草稿或直接提交备货计划")
    @ApiResponse(responseCode = "201", description = "备货计划已创建", useReturnTypeSchema = true)
    @PostMapping("/stock-plans")
    @PreAuthorize("hasAuthority('stockPlans.submit')")
    @ResponseStatus(HttpStatus.CREATED)
    Created create(@Parameter(hidden = true) @RequestAttribute Actor actor, @Valid @RequestBody CreatePlan body) {
        var form = new Form(body.submit(), body.planMonth(), Long.parseLong(body.warehouseId()),
                body.deliveryAddress(), body.remark(), body.items().stream().map(PlanLine::input).toList());
        return new Created(workflow.create(actor, body.requestKey(), form));
    }

    @Operation(summary = "修改草稿或重新提交驳回计划")
    @PutMapping("/stock-plans/{id}")
    @PreAuthorize("hasAuthority('stockPlans.submit')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void edit(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
              @Valid @RequestBody EditPlan body) {
        var form = new Form(body.submit(), body.planMonth(), Long.parseLong(body.warehouseId()),
                body.deliveryAddress(), body.remark(), body.items().stream().map(PlanLine::input).toList());
        workflow.edit(actor, id, body.version(), form);
    }

    @Operation(summary = "删除本人尚未提交的草稿")
    @DeleteMapping("/stock-plans/{id}")
    @PreAuthorize("hasAuthority('stockPlans.submit')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDraft(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
                     @RequestParam long version) {
        if (version < 1) {
            throw BizException.badRequest("版本号必须为正整数");
        }
        workflow.deleteDraft(actor, id, version);
    }

    @Operation(summary = "整单批准或驳回并冻结此次提交快照")
    @ApiResponse(responseCode = "201", description = "已追加审批记录", useReturnTypeSchema = true)
    @PostMapping("/stock-plans/{id}/reviews")
    @PreAuthorize("hasAuthority('stockPlans.review')")
    @ResponseStatus(HttpStatus.CREATED)
    Created review(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
                   @Valid @RequestBody ReviewPlan body) {
        return new Created(workflow.review(actor, id, body.version(), body.requestKey(),
                body.decision(), body.comment()));
    }

    @Operation(summary = "登记采购发货批次并增加在途量")
    @ApiResponse(responseCode = "201", description = "已生成发货批次", useReturnTypeSchema = true)
    @PostMapping("/stock-plans/{id}/deliveries")
    @PreAuthorize("hasAuthority('arrivals.ship') and hasAuthority('stockPlans.purchase')")
    @ResponseStatus(HttpStatus.CREATED)
    Created dispatch(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
                     @Valid @RequestBody Shipment body) {
        var items = body.items().stream()
                .map(line -> new StockPlans.DispatchLine(Long.parseLong(line.planItemId()), line.shippedQty()))
                .toList();
        var form = new StockPlans.Dispatch(body.requestKey(), body.carrierName().strip(),
                body.trackingNo().strip(), body.phoneTail(), body.shippedOn(), body.remark(),
                body.photoKeys() == null ? List.of() : body.photoKeys(), items);
        return new Created(workflow.dispatch(actor, id, body.version(), form));
    }

    @Operation(summary = "按批验收，冲减在途并将合格件入库")
    @ApiResponse(responseCode = "201", description = "已生成验收单", useReturnTypeSchema = true)
    @PostMapping("/arrivals/{id}/deliveries/{deliveryId}/receipts")
    @PreAuthorize("hasAuthority('arrivals.receive')")
    @ResponseStatus(HttpStatus.CREATED)
    Created receive(@Parameter(hidden = true) @RequestAttribute Actor actor, @PathVariable long id,
                    @PathVariable long deliveryId, @Valid @RequestBody InspectDelivery body) {
        var items = body.items().stream()
                .map(line -> new StockPlans.InspectionLine(Long.parseLong(line.deliveryItemId()),
                        line.qualifiedQty(), line.rejectedQty()))
                .toList();
        var form = new StockPlans.Inspection(body.requestKey(), body.remark(), items);
        return new Created(workflow.inspect(actor, id, deliveryId, body.version(), form));
    }
}
