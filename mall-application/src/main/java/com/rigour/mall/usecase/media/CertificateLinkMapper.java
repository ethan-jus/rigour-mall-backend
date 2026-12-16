package com.rigour.mall.usecase.media;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface CertificateLinkMapper {
    boolean clubLicense(@Param("key") String key, @Param("clubId") Long clubId);

    boolean attached(@Param("fileKey") String fileKey);
}
