package com.rigour.mall.web.mini.aftersale;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.usecase.aftersale.AfterSaleAccess;
import com.rigour.mall.usecase.aftersale.AfterSaleCommands;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Apply;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Result;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Return;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@Tag(name = "小程序订单售后")
@RequestMapping("/api/mini/v1/orders/{orderNo}/after-sales")
@PreAuthorize("isAuthenticated()")
public class MiniAfterSaleController {
    private final AfterSaleQueries queries;
    private final AfterSaleCommands commands;

    MiniAfterSaleController(AfterSaleQueries queries, AfterSaleCommands commands) {
        this.queries = queries;
        this.commands = commands;
    }

    @Operation(summary = "查询实签及可申请基础件数")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @GetMapping("/options")
    AfterSaleView.Options options(
            @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @PathVariable String orderNo) {
        return queries.options(AfterSaleAccess.buyer(buyer.userId()), orderNo);
    }

    @Operation(summary = "查询本单售后进度和允许操作")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @GetMapping
    List<AfterSaleQueries.Summary> list(
            @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @PathVariable String orderNo) {
        return queries.list(AfterSaleAccess.buyer(buyer.userId()), orderNo);
    }

    @Operation(summary = "按授权查看明细、操作历史和临时图片链接")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @GetMapping("/{no}")
    AfterSaleView detail(
            @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @PathVariable String orderNo,
            @PathVariable String no) {
        return queries.detail(AfterSaleAccess.buyer(buyer.userId()), orderNo, no);
    }

    @Operation(summary = "按阶段上传私有照片，返回 fileId")
    @ApiResponse(responseCode = "201", description = "成功", useReturnTypeSchema = true)
    @PostMapping(value = "/photos", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> upload(
            @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @PathVariable String orderNo,
            @RequestParam Stage stage,
            @RequestParam(required = false) String no,
            @Parameter(schema = @Schema(type = "string")) @RequestParam(required = false) Long itemId,
            @RequestParam MultipartFile file) {
        long id = commands.upload(AfterSaleAccess.buyer(buyer.userId()), orderNo,
                no, stage, itemId, file);
        return Map.of("fileId", Long.toString(id));
    }

    @Operation(summary = "按实签明细申请售后")
    @ApiResponse(responseCode = "201", description = "成功", useReturnTypeSchema = true)
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Result apply(
            @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @PathVariable String orderNo,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Apply body) {
        return commands.apply(AfterSaleAccess.buyer(buyer.userId()), orderNo, key, body);
    }

    @Operation(summary = "登记客户邮寄退回或取货交接")
    @ApiResponse(responseCode = "200", description = "成功", useReturnTypeSchema = true)
    @PostMapping("/{no}/returns")
    Result register(
            @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @PathVariable String orderNo,
            @PathVariable String no,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody Return body) {
        return commands.register(AfterSaleAccess.buyer(buyer.userId()), orderNo, no, key, body);
    }
}
