package com.rigour.mall.trade.internal;

import com.rigour.mall.trade.api.TradeOrderApprovals.Scope;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface OrderApprovalMapper {
    boolean verificationAhead(@Param("scope") Scope scope, @Param("approval") String approval,
                              @Param("now") LocalDateTime now);

    int expire(@Param("scope") Scope scope);

    int insertChallenge(@Param("id") long id, @Param("scope") Scope scope, @Param("challenge") String challenge,
                        @Param("code") String code, @Param("expiresAt") LocalDateTime expiresAt);

    int approve(@Param("scope") Scope scope, @Param("challenge") String challenge, @Param("code") String code,
                @Param("approval") String approval);

    LocalDateTime activeUntil(@Param("scope") Scope scope, @Param("challenge") String challenge);

    LocalDateTime verifiedUntil(@Param("scope") Scope scope, @Param("approval") String approval);
}
