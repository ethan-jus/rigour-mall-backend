package com.rigour.mall.usecase.dictionary;

import io.swagger.v3.oas.annotations.media.Schema;

/** 供管理端下拉选项和导出共用的字典项。 */
public record DictOption(
        @Schema(description = "字典项业务编码，用于提交筛选条件") String code,
        @Schema(description = "字典项展示名称") String label,
        @Schema(description = "同组显示顺序，数值小的在前") int sortOrder,
        @Schema(description = "当前字典组和选项是否都启用") boolean enabled,
        @Schema(description = "结算方式对应天数，其余类型为空", nullable = true) Integer days) {}
