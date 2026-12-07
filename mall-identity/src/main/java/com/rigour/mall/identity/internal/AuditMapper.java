package com.rigour.mall.identity.internal;

import com.rigour.mall.identity.api.StaffPlatform.*;

import org.apache.ibatis.annotations.*;

import java.util.List;

@Mapper
interface AuditMapper {
    @Insert(
            "INSERT INTO"
                + " iam_audit(actor_id,actor_name,roles,area,action_name,target,result,ip,details)"
                + " VALUES(#{id},#{name},#{roles},#{area},#{action},#{target},#{result},#{ip},#{details})")
    void insert(
            String id,
            String name,
            String roles,
            String area,
            String action,
            String target,
            String result,
            String ip,
            String details);

    @Insert(
            "INSERT INTO iam_audit_unit(audit_id,unit_id) SELECT LAST_INSERT_ID(),unit_id FROM"
                + " iam_account_unit WHERE account_id=#{id}")
    void snapshotUnits(String id);

    String FILTER =
            """
 FROM iam_audit a WHERE (#{scope}='ALL' OR a.actor_id=#{actor} OR (#{scope}='UNIT' AND EXISTS(
     SELECT 1 FROM iam_audit_unit u JOIN iam_account_unit v ON v.unit_id=u.unit_id WHERE u.audit_id=a.id AND v.account_id=#{actor})))
 <if test='q.keyword != null and q.keyword != ""'> AND (a.actor_name LIKE CONCAT('%',#{q.keyword},'%') OR a.action_name LIKE CONCAT('%',#{q.keyword},'%') OR a.target LIKE CONCAT('%',#{q.keyword},'%')) </if>
 <if test='q.area != null and q.area != ""'> AND a.area=#{q.area} </if>
 <if test='q.result != null and q.result != ""'> AND a.result=#{q.result} </if>
 <if test='q.date != null'> AND a.occurred_at &gt;= DATE_SUB(CAST(#{q.date} AS DATETIME),INTERVAL 8 HOUR) AND a.occurred_at &lt; DATE_ADD(CAST(#{q.date} AS DATETIME),INTERVAL 16 HOUR) </if>
""";

    @Select(
            "<script>SELECT"
                + " a.id,a.actor_name,a.roles,a.area,a.action_name,a.target,a.result,a.ip,a.occurred_at,a.details"
                + " "
                    + FILTER
                    + " ORDER BY a.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<Audit> list(String actor, String scope, AuditQuery q, int limit, long offset);

    String BUSINESS_DAY_START = "DATE_SUB(DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR),INTERVAL 8 HOUR)";

    @Select(
            "<script>SELECT COUNT(CASE WHEN a.occurred_at &gt;= "
                    + BUSINESS_DAY_START
                    + " THEN 1 END) AS today, "
                    + "COUNT(CASE WHEN a.occurred_at &gt;= DATE_SUB("
                    + BUSINESS_DAY_START
                    + ",INTERVAL 6 DAY) THEN 1 END) AS week, COUNT(CASE WHEN a.result='FAILURE'"
                    + " THEN 1 END) AS failures, COUNT(DISTINCT a.actor_id) AS actors "
                    + FILTER
                    + "</script>")
    AuditSummary summary(String actor, String scope, AuditQuery q);

    @Select("<script>SELECT COUNT(*) " + FILTER + "</script>")
    long count(String actor, String scope, AuditQuery q);
}
