package com.rigour.mall.contract.api;

import java.time.LocalDateTime;

/** 仅对已完成主体和本人授权核验的内部资料源开放，传入 UTC 时间。 */
public interface VerifiedMandates {
    record Evidence(String clubCode, String signerUserNo, CheckoutContracts.SigningAuthority parties,
                    LocalDateTime verifiedAt, LocalDateTime expiresAt) {
        @Override public String toString() { return "Evidence[已隐藏授权资料]"; }
    }

    /** 首次同步返回 true。重复回执不延长期限，也不覆盖撤销、过期或冲突的授权。 */
    boolean accept(Evidence evidence, long operator);
}
