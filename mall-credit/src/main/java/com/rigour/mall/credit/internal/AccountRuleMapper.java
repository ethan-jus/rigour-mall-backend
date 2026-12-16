package com.rigour.mall.credit.internal;

import com.rigour.mall.credit.api.AccountSettings.Mode;
import com.rigour.mall.credit.api.PaymentTerms.RiskChange;
import com.rigour.mall.credit.internal.model.AccountPolicyRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 支付配置主表串行化同版本写入，档位读写均按集合处理。 */
@Mapper
interface AccountRuleMapper {
    AccountPolicyRow policy(@Param("lock") boolean lock);
    List<Mode> modes();
    List<String> retired();
    boolean cashEnabled(@Param("lock") boolean lock);
    int choose(@Param("version") long version, @Param("code") String code, @Param("actor") long actor);
    int risk(@Param("r") RiskChange risk, @Param("actor") long actor);
    int retire(@Param("codes") List<String> codes, @Param("actor") long actor);
    int change(@Param("rows") List<Mode> rows, @Param("actor") long actor);
    int create(@Param("rows") List<NewTerm> rows, @Param("actor") long actor);

    /** @param id 档位主键
     * @param value 新的信用账期及绑定信息 */
    record NewTerm(long id, Mode value) {}
}
