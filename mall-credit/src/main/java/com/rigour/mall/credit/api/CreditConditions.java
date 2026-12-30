package com.rigour.mall.credit.api;

/**
 * 已核验俱乐部及当前可用账期，不依赖历史账户余额。
 * @param clubCode 采购俱乐部业务编号
 * @param termCode 账期档位编码
 * @param termName 档位名称
 * @param days 自然日账期天数
 * @param termVersion 档位版本
 * @param templateCode 生效合同的模板编码
 */
public record CreditConditions(String clubCode, String termCode, String termName, int days, long termVersion,
                               String templateCode) {}
