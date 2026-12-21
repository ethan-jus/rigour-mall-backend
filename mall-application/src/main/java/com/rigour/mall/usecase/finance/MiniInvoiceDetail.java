package com.rigour.mall.usecase.finance;

import com.rigour.mall.usecase.media.UploadType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

/** 开票详情记录原申请、关联订单开票金额及办理进度，换件后仅返回当前附件信息。 */
public record MiniInvoiceDetail(
        @Schema(description = "申请及当前有效蓝票。") MiniInvoiceSummary invoice,
        @Schema(description = "纳税人识别号，可为空。") String taxNo,
        @Schema(description = "接收邮箱，可为空。") String receiveEmail,
        @Schema(description = "财务登记开票时间（UTC），独立于票面日期。") Instant registeredAt,
        @Schema(description = "当前原件名称，未上传为空。") String fileName,
        @Schema(description = "当前原件 MIME 类型，未上传为空。") String contentType,
        @Schema(description = "原件字节数，未上传或旧件未记录时为空。") Integer fileSize,
        @Schema(description = "当前原件上传时间（UTC），未上传为空。") Instant uploadedAt,
        @ArraySchema(minItems = 1, maxItems = 1, arraySchema = @Schema(description = "唯一关联订单的开票金额及商品摘要。"),
                schema = @Schema(implementation = InvoiceOrder.class)) List<InvoiceOrder> orders,
        @Schema(description = "按发生时间升序排列的办理进度，不含内部备注及历史原件。") List<Progress> history) {

    /** 按订单成交快照提供商品摘要，开票金额沿用申请时该单占用额。 */
    public record InvoiceOrder(
            @Schema(description = "订单编号。") String orderNo,
            @Schema(description = "本单申请金额（元）。") BigDecimal amount,
            @Schema(description = "首个成交商品名称，旧单无明细时为空。") String productName,
            @Schema(description = "实购商品基础件数，旧单无明细时为空。") Long quantity,
            @Schema(description = "实购商品行数，旧单无明细时为空。") Long lineCount,
            @Schema(description = "订单商品快照，含赠品。") List<Product> products) {}

    /** 下单时的购买数量与单位，赠品单独标识，不纳入实购数量和票面分摊。 */
    @Schema(name = "MiniInvoiceProduct")
    public record Product(
            @Schema(description = "SALE 实购或 GIFT 赠品。") String itemKind,
            @Schema(description = "成交商品名称。") String productName,
            @Schema(description = "成交规格。") String skuSpec,
            @Schema(description = "下单时的首图公开地址，无快照时为空。") String coverUrl,
            @Schema(description = "基础数量。") int quantity,
            @Schema(description = "基础单位快照。") String baseUnit,
            @Schema(description = "成交数量，旧单未记录时为空。") Integer saleQuantity,
            @Schema(description = "成交单位，旧单未记录时为空。") String saleUnit,
            @Schema(description = "每销售单位含基础件数，旧单未记录时为空。") Integer packQty,
            @Schema(description = "成交时的在售商品编号，供商品详情跳转。赠品或历史缺失时为空。") String saleProductNo) {}

    /** 与原件下载共享类型判断，未知历史格式只提供二进制下载。 */
    public static String contentTypeOf(String fileName) {
        if (fileName == null) return null;
        var lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpeg")) return UploadType.JPEG.contentType();
        for (var type : UploadType.values()) {
            if (lower.endsWith("." + type.extension())) return type.contentType();
        }
        return "application/octet-stream";
    }

    /** 会员可见的申请办理节点。 */
    public record Progress(
            @Schema(description = "SUBMIT 提交、RETURN_FOR_INFO 退补、RESUBMIT 资料更新、ISSUE 登记或换件。")
            String eventType,
            @Schema(description = "发生时间（UTC）。") Instant occurredAt) {}
}
