package com.rigour.mall.web.admin.aftersale;

import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Check;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Reserve;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Receipt;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Posting;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Closure;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Result;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Review;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Ship;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Stage;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries;
import com.rigour.mall.usecase.aftersale.AfterSaleView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Tag(name = "管理端订单售后")
@RequestMapping("/api/admin/v1/orders/{orderNo}/after-sales")
@PreAuthorize("hasAnyAuthority('orders.afterSale','warehouseDetail.afterSale')")
public class AdminAfterSaleController {
    private final AfterSaleQueries queries;
    private final AfterSaleCommands commands;

    AdminAfterSaleController(AfterSaleQueries queries, AfterSaleCommands commands) {
        this.queries = queries;
        this.commands = commands;
    }

    @Operation(summary = "查询实签及可申请基础件数")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @GetMapping("/options")
    AfterSaleView.Options options(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId) {
        return queries.options(AfterSaleAccess.admin(actor, warehouseId), orderNo);
    }

    @Operation(summary = "查询本单售后进度和允许操作")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @GetMapping
    List<AfterSaleQueries.Summary> list(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId) {
        return queries.list(AfterSaleAccess.admin(actor, warehouseId), orderNo);
    }

    @Operation(summary = "按授权查看明细、操作历史和临时图片链接")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PreAuthorize("hasAnyAuthority('orders','orders.afterSale','warehouseDetail.afterSale')")
    @GetMapping("/{no}")
    AfterSaleView detail(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no) {
        return queries.detail(AfterSaleAccess.admin(actor, warehouseId), orderNo, no);
    }

    @Operation(summary = "按阶段上传私有照片，返回 fileId")
    @ApiResponse(responseCode = "201", description = "成功", useReturnTypeSchema = true)
    @PostMapping(value = "/photos", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> upload(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @RequestParam Stage stage,
            @RequestParam(required = false) String no,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long itemId,
            @RequestParam MultipartFile file) {
        long id = commands.upload(AfterSaleAccess.admin(actor, warehouseId), orderNo,
                no, stage, itemId, file);
        return Map.of("fileId", Long.toString(id));
    }

    @Operation(summary = "按实签明细申请售后")
    @ApiResponse(responseCode = "201", description = "成功", useReturnTypeSchema = true)
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Result apply(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Apply body) {
        return commands.apply(AfterSaleAccess.admin(actor, warehouseId), orderNo, key, body);
    }

    @Operation(summary = "登记客户邮寄退回或取货交接")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/returns")
    Result register(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Return body) {
        return commands.register(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "审核整张售后单")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/reviews")
    Result review(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Review body) {
        return commands.review(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "本仓足量合格时自动入库，差异只登记")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/checks")
    Result check(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Check body) {
        return commands.check(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "登记本仓实际换货补发，不自动签收")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/reshipments")
    Result ship(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Ship body) {
        return commands.ship(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "补货后预占本仓同规格商品")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/reservations")
    Result reserve(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Reserve body) {
        return commands.reserve(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "销售登记换货补发实际签收")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/receipts")
    Result receipt(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Receipt body) {
        return commands.receipt(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "重试尚未入账的退货清算")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/settlements")
    Result settle(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Posting body) {
        return commands.settle(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }

    @Operation(summary = "销售核实整单后结案")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/closures")
    Result close(
            @RequestAttribute Actor actor,
            @PathVariable String orderNo,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long warehouseId,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Closure body) {
        return commands.close(AfterSaleAccess.admin(actor, warehouseId), orderNo, no, key, body);
    }
}
