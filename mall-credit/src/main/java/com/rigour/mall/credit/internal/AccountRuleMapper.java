package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.AccountSettings;
import com.rigour.mall.credit.internal.model.AccountPolicyRow;
import com.rigour.mall.credit.internal.model.AccountTierRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 账期规则与多档预警按集合读取和保存。 */
@Mapper
interface AccountRuleMapper {
    AccountPolicyRow policy();

    List<AccountTierRow> tiers();

    int changePolicy(@Param("value") AccountSettings value, @Param("actor") long actor);

    int changeTerms(@Param("value") AccountSettings value, @Param("actor") long actor);

    int changeTiers(@Param("rows") List<AccountTierRow> rows, @Param("actor") long actor);
}
