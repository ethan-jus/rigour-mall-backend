package com.rigour.mall.contract.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.rigour.mall.contract.api.OrderContractView;
import com.rigour.mall.contract.internal.model.TemplateDraft;
import com.rigour.mall.contract.internal.model.TemplateRow;
import java.util.List;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 模板主档是同一模板下并发操作的唯一加锁入口。 */
@Mapper
interface TemplateManagementMapper extends BaseMapper<TemplateDraft> {
    Long profileId(@Param("code") String code);

    /** @param id 模板主键
     * @param code 后端生成的模板业务编码
     * @param title 支付档位对应的采购合同标题 */
    record NewProfile(long id, String code, String title) {
        public NewProfile {
            // 动态模板沿用来源档位的主键作为后缀，模板主档有自己独立的主键。
            if (id <= 0 || !validTermBinding(code) || title == null || title.isBlank()) {
                throw new IllegalArgumentException("新增账期合同模板的编号或标题无效");
            }
        }

        private static boolean validTermBinding(String code) {
            String prefix = "CT-TERM-";
            if (code == null || !code.startsWith(prefix)) return false;
            try {
                long termId = Long.parseLong(code, prefix.length(), code.length(), 10);
                return termId > 0 && (prefix + termId).equals(code);
            } catch (NumberFormatException ex) {
                return false;
            }
        }
    }

    Set<String> existingCodes(@Param("codes") Set<String> codes);

    int insertProfiles(@Param("rows") List<NewProfile> rows, @Param("actor") long actor);

    List<TemplateRow> profiles(@Param("code") String code);

    TemplateRow edition(@Param("code") String code, @Param("id") long id);

    int nextVersion(@Param("code") String code);

    int advance(@Param("code") String code, @Param("version") int version, @Param("actor") long actor);

    int withdraw(@Param("code") String code, @Param("state") String state, @Param("actor") long actor);

    int activate(@Param("code") String code, @Param("id") long id, @Param("actor") long actor);

    OrderContractView agreement(@Param("orderNo") String orderNo);
}
