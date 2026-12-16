package com.rigour.mall.usecase.finance.ledger;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 私桶附件，每次读取时重新签发访问地址。
 *
 * @param file_key 凭证对象键。
 * @param url 当前请求签发的临时地址。
 */
public record LedgerAttachment(
        @Schema(description = "凭证对象键。") String file_key,
        @Schema(description = "当前请求签发的临时地址。") String url) {}
