package com.rigour.mall.contract.api;

/**
 * 当前可用于建单的合同模板版本。
 *
 * @param id 具体模板版本主键，用于冻结合同关联。
 * @param templateCode 模板业务编码。
 * @param version 该模板版本行的并发版本，用于核验报价后有无变更。
 */
public record ContractTemplate(long id, String templateCode, long version) {}
