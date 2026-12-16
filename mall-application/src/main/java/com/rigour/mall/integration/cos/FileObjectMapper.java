package com.rigour.mall.integration.cos;

import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Uploader;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 所有读写都限定在业务域和单据内。删除重试需要能查到已删除的记录。 */
@Mapper
interface FileObjectMapper {
    record Row(long id, String objectKey, String originalName, String mimeType, long size,
               String sha256, Uploader uploader, long uploaderId, Instant createdAt, boolean deleted) {}

    int insert(@Param("owner") Owner owner, @Param("file") Metadata file);

    List<Row> find(@Param("owner") Owner owner, @Param("ids") Collection<Long> ids);

    record Reference(long businessId, long id, String objectKey, String originalName, String mimeType,
                     long size, String sha256, Uploader uploader, long uploaderId, Instant createdAt) {}

    List<Reference> references(@Param("domain") String domain, @Param("ids") Collection<Long> ids);

    List<Row> list(@Param("owner") Owner owner);

    int markDeleted(@Param("owner") Owner owner, @Param("id") long id);
}
