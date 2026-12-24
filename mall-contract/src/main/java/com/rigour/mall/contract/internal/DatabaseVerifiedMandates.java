package com.rigour.mall.contract.internal;

import com.rigour.mall.contract.api.ContractError;
import com.rigour.mall.contract.api.VerifiedMandates;
import com.rigour.mall.foundation.IdGenerator;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 授权仅由已核验的凭据同步，任何已有记录发生差异都交回核验源处理。 */
@Service
class DatabaseVerifiedMandates implements VerifiedMandates {
    private final CheckoutContractMapper mapper;
    private final IdGenerator ids;

    DatabaseVerifiedMandates(CheckoutContractMapper mapper, IdGenerator ids) {
        this.mapper = mapper;
        this.ids = ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean accept(Evidence e, long operator) {
        var now = LocalDateTime.now(ZoneOffset.UTC);
        if (operator <= 0 || e == null || e.parties() == null || !valid(e.clubCode(), 64)
                || !valid(e.signerUserNo(), 32) || e.verifiedAt() == null || e.verifiedAt().isAfter(now)
                || e.expiresAt() != null && !e.expiresAt().isAfter(now)) {
            throw ContractError.AUTHORITY_INVALID.exception();
        }
        var p = e.parties();
        if (!valid(p.buyerName(), 200) || !valid(p.buyerCode(), 64) || !valid(p.sellerName(), 200)
                || !valid(p.sellerCode(), 64) || !valid(p.signerName(), 80) || !valid(p.authorizationNo(), 64)) {
            throw ContractError.AUTHORITY_INVALID.exception();
        }
        long id = ids.nextId();
        mapper.registerAuthority(id, e, operator);
        Long stored = mapper.matchedAuthority(e);
        if (stored == null) throw ContractError.AUTHORITY_CONFLICT.exception();
        return stored == id;
    }

    private static boolean valid(String value, int limit) {
        return value != null && value.length() <= limit && !value.isBlank() && value.equals(value.strip())
                && value.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)
                && value.codePoints().anyMatch(c -> !Character.isSpaceChar(c));
    }
}
