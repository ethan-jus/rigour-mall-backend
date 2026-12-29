package com.rigour.mall.contract.api;

/**
 * 当前可用于建单的合同模板版本。
 *
 * @param id 具体模板版本主键，用于冻结合同关联。
 * @param templateCode 模板业务编码。
 * @param versionNo 合同模板业务版本号，与模板编码共同确定一份合同内容。
 * @param version 该模板版本行的并发版本，用于核验报价后有无变更。
 * @param sellerName 本生效版本的乙方名称，签署时随原文一起冻结。
 */
public record ContractTemplate(long id, String templateCode, int versionNo, long version, String sellerName) {}
