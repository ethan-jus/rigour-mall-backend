package com.rigour.mall.web.admin;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface SystemDictMapper {
    record DictRow(String dictCode, String itemCode, String itemLabel, int sortOrder) {}

    List<DictRow> selectActiveItemsByCodes(@Param("codes") List<String> codes);
}
