package com.rigour.mall.catalog.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.catalog.internal.model.CashOrderRuleRow;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 现金折扣周期配置的运营持久化。 */
@Mapper
interface CashOrderRuleMapper extends BaseMapper<CashOrderRuleRow> {
    CashOrderRuleRow find(@Param("id") long id, @Param("lock") boolean lock);

    List<CashOrderRuleRow> page(@Param("name") String name, @Param("enabled") Boolean enabled,
                                @Param("offset") long offset, @Param("size") int size);

    long count(@Param("name") String name, @Param("enabled") Boolean enabled);

    long activeCount(@Param("name") String name, @Param("enabled") Boolean enabled, @Param("now") LocalDateTime now);

    List<CashOrderRuleRow> activeSalesRules(@Param("now") LocalDateTime now, @Param("lock") boolean lock);

    int updateRule(@Param("row") CashOrderRuleRow row);

    int updateStatus(@Param("actorId") long actorId, @Param("id") long id, @Param("version") long version,
                     @Param("enabled") boolean enabled);

    int deleteRule(@Param("actorId") long actorId, @Param("id") long id, @Param("version") long version);
}
