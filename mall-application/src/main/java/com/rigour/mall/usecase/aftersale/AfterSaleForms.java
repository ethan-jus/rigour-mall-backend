package com.rigour.mall.usecase.aftersale;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class AfterSaleForms {
    private AfterSaleForms() {}

    public enum Type { RETURN_REFUND, EXCHANGE }
    public enum Stage { APPLY, RETURN_SHIP, WAREHOUSE_CHECK, EXCHANGE_SHIP }
    public enum ReturnMode { EXPRESS, PICKUP }
    public enum DeliveryMode { EXPRESS, SELF }
    public enum Quality { QUALIFIED, DAMAGED, REJECTED }

    @Schema(name = "AfterSaleSelection", description = "实签明细 ID 来自可申请查询，按基础件申请")
    public record Selection(@Schema(type = "string") @Positive long receiptId, @Positive int quantity) {}

    @Schema(name = "AfterSaleApply", description = "提交退换申请。原因必填，附件使用同订单 APPLY 上传所得 ID")
    public record Apply(@NotNull Type type, @NotBlank @Size(max = 32) String reason,
                        @Size(max = 500) String description,
                        @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid Selection> items,
                        @ArraySchema(schema = @Schema(implementation = String.class))
                        @NotNull @Size(max = 10) List<@NotNull @Positive Long> fileIds) {}

    @Schema(name = "AfterSaleReview", description = "按整张售后单批准或驳回，驳回必须写明原因")
    public record Review(@Positive long version, @NotNull Boolean approve, @Size(max = 500) String remark) {}

    @Schema(name = "AfterSaleReturn", description = "邮寄填写承运方、运单及凭证，取货填写交接说明")
    public record Return(@Positive long version, @NotNull ReturnMode mode, @Size(max = 80) String carrier,
                         @Size(max = 64) String trackingNo, @Size(max = 500) String remark,
                         @ArraySchema(schema = @Schema(implementation = String.class))
                         @NotNull @Size(max = 10) List<@NotNull @Positive Long> fileIds,
                         @Schema(description = "顺丰、中通面单电话尾号，省略时使用订单联系人", example = "0123")
                         @Pattern(regexp = "[0-9]{4}") @JsonInclude(JsonInclude.Include.NON_NULL) String phoneTail) {
        public Return(long version, ReturnMode mode, String carrier, String trackingNo, String remark,
                      List<Long> fileIds) {
            this(version, mode, carrier, trackingNo, remark, fileIds, null);
        }
    }

    @Schema(name = "AfterSaleCheck", description = "按明细登记本次实物核收，差异需说明，拒收时实收为零")
    public record Check(@Positive long version,
                        @Schema(type = "string") @Positive long itemId, @NotNull @Min(0) Integer quantity,
                        @NotNull Quality quality, @Size(max = 500) String remark,
                        @ArraySchema(schema = @Schema(implementation = String.class))
                        @NotNull @Size(max = 10) List<@NotNull @Positive Long> fileIds) {}

    @Schema(name = "AfterSaleShip", description = "合格换货明细一次补发，快递必填运单，上传 1 至 10 张新商品照片")
    public record Ship(@Positive long version,
                       @Schema(type = "string") @Positive long itemId, @NotNull DeliveryMode mode,
                       @Size(max = 80) String carrier, @Size(max = 64) String trackingNo,
                       @Size(max = 500) String remark,
                       @ArraySchema(schema = @Schema(implementation = String.class))
                       @NotNull @Size(min = 1, max = 10) List<@NotNull @Positive Long> fileIds,
                       @Schema(description = "顺丰、中通面单电话尾号，省略时使用订单联系人", example = "0123")
                       @Pattern(regexp = "[0-9]{4}") @JsonInclude(JsonInclude.Include.NON_NULL) String phoneTail) {
        public Ship(long version, long itemId, DeliveryMode mode, String carrier, String trackingNo,
                    String remark, List<Long> fileIds) {
            this(version, itemId, mode, carrier, trackingNo, remark, fileIds, null);
        }
    }

    @Schema(name = "AfterSaleReserve", description = "补货后重新尝试预占本仓同规格商品")
    public record Reserve(@Positive long version, @Schema(type = "string") @Positive long itemId) {}

    @Schema(name = "AfterSaleReceipt", description = "由销售根据客户实际签收依据登记补发签收")
    public record Receipt(@Positive long version, @Schema(type = "string") @Positive long itemId,
                          @NotBlank @Size(max = 500) String remark) {}

    @Schema(name = "AfterSaleClosure", description = "销售确认整张售后单已办完")
    public record Closure(@Positive long version, @Size(max = 500) String remark) {}

    @Schema(name = "AfterSalePosting", description = "重试未入账的退货清算，不重发退款")
    public record Posting(@Positive long version) {}

    @Schema(name = "AfterSaleResult")
    public record Result(String afterSaleNo) {}
}
