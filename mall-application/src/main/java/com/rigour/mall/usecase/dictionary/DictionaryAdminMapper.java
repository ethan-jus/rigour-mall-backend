package com.rigour.mall.usecase.dictionary;

import com.rigour.mall.usecase.dictionary.DictionaryAdmin.Group;
import com.rigour.mall.usecase.dictionary.DictionaryAdmin.Item;
import com.rigour.mall.usecase.dictionary.DictionaryAdmin.Row;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface DictionaryAdminMapper {
    List<Group> groups();
    Group lock(@Param("id") long id);
    List<Row> items(@Param("groupId") Long groupId);
    boolean duplicate(@Param("groupId") long groupId, @Param("id") Long id, @Param("code") String code, @Param("label") String label);
    void insertGroup(@Param("id") long id, @Param("code") String code, @Param("name") String name,
                     @Param("remark") String remark, @Param("enabled") boolean enabled, @Param("actor") long actor);
    void updateGroup(@Param("id") long id, @Param("name") String name, @Param("remark") String remark,
                     @Param("enabled") boolean enabled, @Param("actor") long actor);
    void insertItem(@Param("g") Group group, @Param("i") Item item, @Param("actor") long actor);
    void updateItem(@Param("g") Group group, @Param("i") Item item, @Param("actor") long actor);
}
