package com.rigour.mall.finance.api.ledger;

/**
 * 凭证附件持久化数据，不保存临时访问链接。
 *
 * @param fileName 原始上传文件名。
 * @param fileRef 私有对象引用 JSON，包含 file_key 和空 url。
 */
public record LedgerVoucherFile(
        String fileName,
        String fileRef) {}
