package com.rigour.mall.support.internal;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface FaqMapper {
    List<FaqRow> selectForStaff();
    List<FaqRow> selectPublished(@Param("shortcutOnly") boolean shortcutOnly);
    Integer lockShortcutLimit();
    List<Long> activeShortcutIds();
    FaqRow lockQuestion(@Param("id") long id);
    void insertQuestion(@Param("row") FaqRow row, @Param("operatorId") long operatorId);
    int updateQuestion(@Param("row") FaqRow row, @Param("operatorId") long operatorId);
    int deleteQuestion(@Param("id") long id, @Param("expectedVersion") long expectedVersion, @Param("operatorId") long operatorId);
}
