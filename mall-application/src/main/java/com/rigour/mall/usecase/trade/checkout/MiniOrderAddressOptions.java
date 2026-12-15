package com.rigour.mall.usecase.trade.checkout;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 按实际采购主体加载的收货选项。
 *
 * @param clubId 最终选定的俱乐部ID，个人采购为空。
 * @param items 当前采购主体下有权使用的收货地址。
 */
public record MiniOrderAddressOptions(
        @Schema(description = "最终选定的俱乐部ID，以字符串传输；个人采购为 null。") String clubId,
        @Schema(description = "当前采购主体可选的有效地址。") List<MiniOrderAddressOption> items) {}
