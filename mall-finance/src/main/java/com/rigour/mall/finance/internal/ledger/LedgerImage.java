package com.rigour.mall.finance.internal.ledger;

import java.time.LocalDateTime;

/**
 * 随单凭证及补传证据。
 *
 * @param id 凭证图片主键。
 * @param voucherNo 系统收款单号或付款单号。
 * @param fileName 上传文件名。
 * @param fileRef 私有对象 JSON。
 * @param actor 上传员工主键。
 * @param supplementedAt 结清后的补传批次时间，随单凭证为空。
 */
public record LedgerImage(
        long id,
        String voucherNo,
        String fileName,
        String fileRef,
        long actor,
        LocalDateTime supplementedAt) {}
