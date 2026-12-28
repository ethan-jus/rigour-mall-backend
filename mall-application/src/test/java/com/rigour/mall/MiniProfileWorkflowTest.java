package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.config.RedisTokenService;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.UserDirectory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

class MiniProfileWorkflowTest extends AdminHttpTestSupport {
    @Autowired RedisTokenService tokens;
    @Autowired UserDirectory users;
    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void changesArePartialAndClubMembershipIsCheckedOnReadAndWrite() throws Exception {
        jdbc.update("""
                INSERT INTO identity_user (id, user_no, verified_phone, phone_verified_at)
                VALUES (61801, 'PROFILE-1', '13800061801', UTC_TIMESTAMP(6)), (61802, 'PROFILE-2', NULL, NULL)
                """);
        jdbc.update("INSERT INTO customer_club (id, club_code, name) VALUES (61803, 'PROFILE-C', '测试球房')");
        jdbc.update("""
                INSERT INTO customer_club_purchase_role
                    (id, club_id, user_id, role_type, member_name, member_phone, effective_at)
                VALUES (61804, 61803, 61801, 'OWNER', '测试负责人', '13800061801', UTC_TIMESTAMP(6) - INTERVAL 1 DAY)
                """);
        String member = tokens.issueMiniToken(61801, 1, "app", "user1").accessToken();
        String other = tokens.issueMiniToken(61802, 1, "app", "user2").accessToken();
        call(null, null, 401);
        assertThat(call(other, null, 200).hasNonNull("verifiedPhone")).isFalse();
        call(other, Map.of("primaryClubId", "61803"), 403);
        call(member, Map.of("displayName", "  小林 ", "gender", "FEMALE", "bio", "练球",
                "birthday", "2000-02-29", "province", "浙江省", "city", "杭州市", "district", "西湖区",
                "primaryClubId", "61803"), 204);
        call(member, Map.of("bio", "新简介"), 204);
        call(member, Map.of("bio", "不应写入", "primaryClubId", "61805"), 403);
        for (var invalid : List.of(Map.of("gender", "other"), Map.of("birthday", "2001-02-29"),
                Map.of("birthday", "2999-01-01"), Map.of("displayName", "甲"), Map.of("displayName", "甲@乙"),
                Map.of("displayName", "甲".repeat(25)), Map.of("bio", "甲".repeat(201)),
                Map.of("city", "乙".repeat(65)), Map.of("primaryClubId", "9999999999999999999"))) {
            call(member, invalid, 400);
        }
        var profile = call(member, null, 200);
        assertThat(profile.path("displayName").asString()).isEqualTo("小林");
        assertThat(profile.path("verifiedPhone").asString()).isEqualTo("13800061801");
        assertThat(profile.path("primaryClubName").asString()).isEqualTo("测试球房");
        assertThat(profile.path("primaryClubId").asString()).isEqualTo("61803");
        assertThat(profile.path("birthday").asString()).isEqualTo("2000-02-29");
        assertThat(profile.path("gender").asString()).isEqualTo("FEMALE");
        assertThat(profile.path("district").asString()).isEqualTo("西湖区");
        assertThat(profile.path("bio").asString()).isEqualTo("新简介");
        assertThat(call(other, null, 200).hasNonNull("bio")).isFalse();

        jdbc.update("UPDATE customer_club_purchase_role SET revoked_at = UTC_TIMESTAMP(6) WHERE id = 61804");
        assertThat(call(member, null, 200).hasNonNull("primaryClubId")).isFalse();
        call(member, Map.of("primaryClubId", "61803"), 403);
        call(member, Map.of("displayName", "甲".repeat(24), "bio", "", "birthday", "", "gender", "",
                "primaryClubId", ""), 204);
        var cleared = call(member, null, 200);
        assertThat(cleared.hasNonNull("birthday") || cleared.hasNonNull("bio") || cleared.hasNonNull("gender")).isFalse();
        assertThat(cleared.path("displayName").asString()).hasSize(24);
    }

    @Test
    void staleAdminFormCannotOverwriteMemberChanges() throws Exception {
        jdbc.update("INSERT INTO identity_user (id, user_no, display_name) VALUES (61810, 'PROFILE-10', '原名字')");
        var old = users.get(61810).user();
        String member = tokens.issueMiniToken(61810, old.version(), "app", "user10").accessToken();
        call(member, Map.of("displayName", "新名字"), 204);
        var stale = new UserDirectory.UserUpdateCommand(old.displayName(), null, null, null, "改备注");
        assertThatThrownBy(() -> users.update(61810, old.version(), stale, 1))
                .isInstanceOfSatisfying(BizException.class, ex -> assertThat(ex.httpStatus()).isEqualTo(409));
        assertThat(call(member, null, 200).path("displayName").asString()).isEqualTo("新名字");
        var fresh = users.get(61810).user();
        var edit = new UserDirectory.UserUpdateCommand(fresh.displayName(), null, null, null, "改备注");
        assertThat(users.update(61810, fresh.version(), edit, 1).user().remark()).isEqualTo("改备注");
    }

    private JsonNode call(String token, Map<String, String> patch, int expected) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mini/v1/profile"));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (patch != null) {
            request.header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(json.writeValueAsString(patch)));
        }
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        return response.body().isEmpty() ? null : json.readTree(response.body());
    }
}
