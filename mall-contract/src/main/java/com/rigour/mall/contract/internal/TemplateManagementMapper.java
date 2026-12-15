package com.rigour.mall.contract.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.internal.model.TemplateDraft;
import com.rigour.mall.contract.internal.model.TemplateRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 模板主档是同一模板下并发操作的唯一加锁入口。 */
@Mapper
interface TemplateManagementMapper extends BaseMapper<TemplateDraft> {
    List<TemplateRow> profiles(@Param("code") String code);

    TemplateRow edition(@Param("code") String code, @Param("id") long id);

    int nextVersion(@Param("code") String code);

    int advance(@Param("code") String code, @Param("version") int version, @Param("actor") long actor);

    int withdraw(@Param("code") String code, @Param("state") String state, @Param("actor") long actor);

    int activate(@Param("code") String code, @Param("id") long id, @Param("actor") long actor);

    OrderContractView agreement(@Param("orderNo") String orderNo, @Param("orderId") long orderId);
}
