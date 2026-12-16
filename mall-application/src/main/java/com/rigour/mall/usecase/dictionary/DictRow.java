package com.rigour.mall.usecase.dictionary;

/**
 * 已启用的系统字典项查询结果。
 *
 * @param dictCode 业务字典类型编码
 * @param itemCode 字典项业务编码
 * @param itemLabel 字典项展示名称
 * @param sortOrder 同一类型内的显示顺序，数值小的在前
 */
record DictRow(String dictCode, String itemCode, String itemLabel, int sortOrder, boolean enabled, Integer days) {}
