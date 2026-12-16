package com.rigour.mall.finance.api.ledger;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 一次已校验的资金确认，业务编号由财务域生成。
 *
 * @param balance 已锁定且核对过版本的账款。
 * @param actorId 当前财务员工主键，系统自动核销时为空。
 * @param transactionNo 真实银行或渠道交易流水号。
 * @param channel 收款渠道，应付为空。
 * @param manual 是否为手工核对的账期银行凭证，禁止占用线上支付的流水号。
 * @param amount 本次核销或付款金额。
 * @param receivedAt 渠道到账时间或线下登记时间，UTC。
 * @param files 本次核销关联的私桶凭证。
 */
public record LedgerPosting(
        LedgerBalance balance,
        Long actorId,
        String transactionNo,
        String channel,
        boolean manual,
        BigDecimal amount,
        LocalDateTime receivedAt,
        List<LedgerVoucherFile> files) {}
