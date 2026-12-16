package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 已结清的供应商付款补传入参。
 *
 * @param version 已结清账款版本。
 * @param fileKeys 待补传的私桶图片对象键，1 至 10 张。
 */
public record PaymentSupplement(
        @Schema(description = "已结清账款版本。") long version,
        @Schema(description = "待补传的私桶图片对象键，1 至 10 张。") List<String> fileKeys) {}
