package com.rigour.mall.support.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface FaqMapper extends BaseMapper<FaqRow> {
    List<FaqRow> selectForStaff();
    List<FaqRow> selectPublished(@Param("shortcutOnly") boolean shortcutOnly);
    Integer lockShortcutLimit();
    List<Long> activeShortcutIds();
    FaqRow lockQuestion(@Param("id") long id);
    int updateQuestion(@Param("row") FaqRow row);
    int deleteQuestion(@Param("id") long id, @Param("expectedVersion") long expectedVersion);
}
