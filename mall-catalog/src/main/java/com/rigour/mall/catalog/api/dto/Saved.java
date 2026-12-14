package com.rigour.mall.catalog.api.dto;

/**
 * 后台新增或编辑货架成功的返回结果。
 *
 * @param saleProductNo 已保存货架的唯一业务编号，用于继续查询和编辑。
 * @param version 本次保存得到的货架乐观锁版本，首次创建为 1。
 */
public record Saved(String saleProductNo, long version) {}
