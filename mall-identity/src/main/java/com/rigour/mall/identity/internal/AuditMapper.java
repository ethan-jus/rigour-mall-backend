package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
interface AuditMapper {
    void insert(
            @Param("id") long id,
            @Param("actorId") Long actorId,
            @Param("actorName") String actorName,
            @Param("roles") String roles,
            @Param("area") String area,
            @Param("action") String action,
            @Param("target") String target,
            @Param("result") String result,
            @Param("ip") String ip,
            @Param("details") String details);

    void snapshotUnits(@Param("auditId") long auditId, @Param("actorId") long actorId);

    List<Audit> list(
            @Param("actor") long actor,
            @Param("scope") String scope,
            @Param("q") AuditQuery q,
            @Param("limit") int limit,
            @Param("offset") long offset);

    AuditSummary summary(
            @Param("actor") long actor,
            @Param("scope") String scope,
            @Param("q") AuditQuery q);

    long count(
            @Param("actor") long actor,
            @Param("scope") String scope,
            @Param("q") AuditQuery q);
}
