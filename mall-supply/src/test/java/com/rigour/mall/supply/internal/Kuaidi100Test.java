package com.rigour.mall.supply.internal;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.supply.api.Logistics.Kind;
import com.rigour.mall.supply.api.Logistics.Parcel;
import com.rigour.mall.supply.api.WarehouseFulfillment;
import com.rigour.mall.supply.internal.TrackingMapper.Bill;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class Kuaidi100Test {
    private static final String URL = "https://test.invalid/api/callback/v1/kuaidi100/tracking";
    private static final String EVENT = """
            {"status":"shutdown","lastResult":{"status":"200","com":"shunfeng","nu":"SF123456","state":"3",
            "data":[{"ftime":"2026-12-20 10:00:00","context":"揽收"},
                    {"time":"2026-12-20 13:00:00","context":"签收 13800000000"}]}}
            """;
    private final ObjectMapper json = new ObjectMapper();
    private final TrackingMapper db = mock(TrackingMapper.class);
    private final Parcel parcel = new Parcel(Kind.CUSTOMER, "PS1", 0);
    private final Bill bill = new Bill(7, "shunfeng", "SF123456", "1234", "PENDING",
            0, null, null, null, null, null, null, 1);
    private final Kuaidi100 client = new Kuaidi100(json, true, "key", "customer", URL, "x".repeat(32)) {
        @Override
        JsonNode post(String path, Map<String, String> fields) {
            var request = json.readTree(fields.get("param"));
            if ("/query.do".equals(path)) {
                assertThat(request.path("com").asString()).isEqualTo("shunfeng");
                assertThat(request.path("phone").asString()).isEqualTo("1234");
                assertThat(fields.get("sign")).matches("[A-F0-9]{32}");
                return json.readTree(EVENT).path("lastResult");
            }
            assertThat(request.at("/parameters/phone").asString()).isEqualTo("1234");
            assertThat(request.at("/parameters/callbackurl").asString()).isEqualTo(URL + "?id=7");
            salt = request.at("/parameters/salt").asString();
            return json.readTree("{\"returnCode\":\"200\"}");
        }
    };
    private String salt;
    private final DatabaseLogistics service = new DatabaseLogistics(db, new IdGenerator(1), json, client,
            new TransactionTemplate(mock(PlatformTransactionManager.class)));

    private String sign(String body) throws Exception {
        return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("MD5")
                .digest((body + salt).getBytes(UTF_8)));
    }

    private String parsedText(String text) {
        var result = json.readTree(EVENT).path("lastResult");
        ((tools.jackson.databind.node.ObjectNode) result.path("data").get(1)).put("context", text);
        return Kuaidi100.parse(bill, result).nodes().getFirst().context();
    }

    @Test
    void masksMiddleDigitsOnlyAndLeavesUpstreamMasksUntouched() {
        assertThat(parsedText("收件人 15912345678，寄件人 186-9876-0012，电话 135 6789 0023"))
                .isEqualTo("收件人 159****5678，寄件人 186****0012，电话 135****0023");
        String masked = "快递员：***********，客户 159****5678，客服电话 95554";
        assertThat(parsedText(masked)).isEqualTo(masked);
    }

    @Test
    void actionFollowingCourierRoleDoesNotIdentifyCustomerAsCourier() {
        assertThat(parsedText("快递员王致电（13800000001），快递员沈某（13800000002）"))
                .isEqualTo("快递员王致电（138****0001），快递员沈某（13800000002）");
        assertThat(parsedText("快递员已拨通（13800000007），客服回拨 13800000008"))
                .isEqualTo("快递员已拨通（138****0007），客服回拨 138****0008");
        assertThat(parsedText("快递员联系您（13800000007），快递员致电（13800000008）"))
                .isEqualTo("快递员联系您（138****0007），快递员致电（138****0008）");
        assertThat(parsedText("快递员联系张三（13800000001），客服致电李四（13800000002）"))
                .isEqualTo("快递员联系张三（138****0001），客服致电李四（138****0002）");
    }

    @Test
    void recognizesLabeledCourierPhoneAfterName() {
        assertThat(parsedText("快递员张三，电话：13800000001，派送员：张三 13800000002，揽收员张三【13800000003】"))
                .isEqualTo("快递员张三，电话：13800000001，派送员：张三 13800000002，揽收员张三【13800000003】");
        assertThat(parsedText("快递员张三，客户电话：13800000004，收件人李四 13800000005"))
                .isEqualTo("快递员张三，客户电话：138****0004，收件人李四 138****0005");
    }

    @Test
    void preservesOnlyIdentifiedCourierAndServiceContactsWithinEachNode() {
        assertThat(parsedText("请联系快递员:13800000001，收件人:13800000002，客服热线95554"))
                .isEqualTo("请联系快递员:13800000001，收件人:138****0002，客服热线95554");
        assertThat(parsedText("【网点】的张三（13800000003）正在为您派件，寄件人电话 13800000004"))
                .isEqualTo("【网点】的张三（13800000003）正在为您派件，寄件人电话 138****0004");
        assertThat(parsedText("揽收人：李四 (13800000005)，客服电话：13800000006"))
                .isEqualTo("揽收人：李四 (13800000005)，客服电话：13800000006");
        assertThat(parsedText("快递员联系收件人（13800000007），派件员：138****0008，电话 138 0000 0009"))
                .isEqualTo("快递员联系收件人（138****0007），派件员：138****0008，电话 138****0009");
        assertThat(parsedText("收件人（13800000010）已签收，寄件人 138-0000-0011，13800000012"))
                .isEqualTo("收件人（138****0010）已签收，寄件人 138****0011，138****0012");
    }

    @Test
    void subscriptionAndSignedPushOnlyUpdateLogistics() throws Exception {
        when(db.find(parcel)).thenReturn(bill);
        when(db.claim(bill, true)).thenReturn(1);
        service.refresh(parcel);
        verify(db).subscribed(7, 2);
        when(db.get(7)).thenReturn(bill);
        when(db.shipments(7)).thenReturn(List.of(19L, 20L));
        var utc = LocalDateTime.of(2026, 12, 20, 5, 0);
        when(db.update(eq(7L), eq(1L), eq("SIGNED"), eq(utc), eq(utc),
                anyString(), eq("CLOSED"), eq(true), isNull())).thenReturn(1);
        assertThat(service.callback(7, EVENT, "invalid")).isFalse();
        assertThat(service.callback(8, EVENT, sign(EVENT))).isFalse();
        String wrong = EVENT.replace("SF123456", "SF123457");
        assertThat(service.callback(7, wrong, sign(wrong))).isFalse();
        verify(db, never()).shipments(anyLong());
        assertThat(service.callback(7, EVENT, sign(EVENT))).isTrue();
        verify(db).project(anyLong(), eq(19L), eq(7L));
        verify(db).project(anyLong(), eq(20L), eq(7L));
        var snapshot = Kuaidi100.parse(bill, json.readTree(EVENT).path("lastResult"));
        assertThat(snapshot.nodes().getFirst().context()).startsWith("签收").doesNotContain("13800000000");
        var saved = new Bill(7, "shunfeng", "SF123456", "1234", "CLOSED", 0, utc, "SIGNED", utc, utc,
                json.writeValueAsString(snapshot.nodes()), null, 3);
        when(db.get(7)).thenReturn(saved);
        assertThat(service.callback(7, EVENT, sign(EVENT))).isTrue();
        String old = EVENT.replace("13:00", "11:00").replace("\"state\":\"3\"", "\"state\":\"0\"");
        assertThat(service.callback(7, old, sign(old))).isTrue();
        verify(db, times(1)).shipments(anyLong());
    }

    @Test
    void legacyDispatchIdempotencyPayloadOmitsAbsentTail() {
        var legacy = new WarehouseFulfillment.Dispatch("key", 1, "顺丰", "SF000001", null);
        assertThat(json.writeValueAsString(legacy)).doesNotContain("phoneTail");
        var withTail = new WarehouseFulfillment.Dispatch("key", 1, "顺丰", "SF000001", "0123");
        assertThat(json.valueToTree(withTail).path("phoneTail").asString()).isEqualTo("0123");
    }

    @Test
    void warehouseTailIsOptionalAndDoesNotChangeTheContact() {
        when(db.phone(5)).thenReturn("9999");
        service.warehouse(Kind.TRANSFER, "DB1", 5, "中通快递", "000001", "0123");
        service.warehouse(Kind.PURCHASE, "FH1", 5, "顺丰速运", "SF000002", null);
        service.warehouse(Kind.PURCHASE, "FH2", 5, "圆通速递", "YT000003", "0123");
        verify(db).insert(anyLong(), eq("TRANSFER:DB1"), eq("zhongtong"), eq("000001"), eq("0123"), isNull());
        verify(db).insert(anyLong(), eq("PURCHASE:FH1"), eq("shunfeng"), eq("SF000002"), eq("9999"), isNull());
        verify(db).insert(anyLong(), eq("PURCHASE:FH2"), eq("yuantong"), eq("YT000003"), isNull(), isNull());
        verify(db).phone(5);
    }

    @Test
    void unknownCarrierAndMissingPhoneAreLocalOnly() {
        service.register(parcel, "ORDER:1", "线下专车", "CAR123", "13800001234");
        verify(db).insert(anyLong(), eq("ORDER:1"), eq(""), eq("CAR123"), isNull(), contains("承运商"));
        service.register(parcel, "ORDER:2", "顺丰", "SF000001", null);
        verify(db).insert(anyLong(), eq("ORDER:2"), eq("shunfeng"), eq("SF000001"), isNull(), contains("电话"));
        service.register(parcel, "ORDER:3", "顺丰速运", "SF000002", "13800001234");
        verify(db).insert(anyLong(), eq("ORDER:3"), eq("shunfeng"), eq("SF000002"), eq("1234"), isNull());
    }

    @Test
    void closedRefreshOnlyReadsLocalCache() {
        var current = new Bill(7, "shunfeng", "SF123456", "1234", "CLOSED", 0, null, "SIGNED", null,
                null, "[]", null, 2);
        when(db.find(parcel)).thenReturn(current);
        assertThat(service.refresh(parcel).state()).isEqualTo("SIGNED");
        verify(db, never()).claim(any(), anyBoolean());
    }

    @Test
    void shorterSnapshotAtSameTimeCannotEraseHistory() {
        var data = json.readTree(EVENT).path("lastResult");
        var full = Kuaidi100.parse(bill, data);
        var current = new Bill(7, "shunfeng", "SF123456", "1234", "ACTIVE", 0, full.latest(),
                "IN_TRANSIT", full.latest(), null, json.writeValueAsString(full.nodes()), null, 3);
        var old = new Kuaidi100.Snapshot("COLLECTED", full.latest(), List.of(full.nodes().getFirst()));
        assertThat(service.older(current, old)).isTrue();
        assertThat(service.older(current, full)).isFalse();
    }

    @Test
    void abortBeforeSubscriptionReplyDoesNotSpendRetriesOrAcknowledgeLostUpdates() throws Exception {
        client.subscribe(bill);
        String abort = EVENT.replace("shutdown", "abort");
        var stopped = new Bill(7, "shunfeng", "SF123456", "1234", "POLL_ONLY", 0, null, null, null,
                null, null, null, 2);
        when(db.get(7)).thenReturn(bill, bill, stopped);
        when(db.abort(7, 1)).thenReturn(0, 1);
        assertThat(service.callback(7, abort, sign(abort))).isFalse();
        for (int n = 0; n < 6; n++) {
            assertThat(service.callback(7, abort, sign(abort))).isTrue();
        }
        verify(db, times(2)).abort(7, 1);
        verify(db, never()).retry(anyLong(), anyLong(), anyString());
    }

    @Test
    void activeRefreshCollectsRealTimeResultAndDeniesRepeatedCalls() {
        var active = new Bill(7, "shunfeng", "SF123456", "1234", "ACTIVE", 0, null, null, null,
                null, null, null, 2);
        when(db.find(parcel)).thenReturn(active);
        when(db.claim(active, true)).thenReturn(1, 0);
        service.refresh(parcel);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.refresh(parcel))
                .isInstanceOf(com.rigour.mall.foundation.BizException.class);
        verify(db).update(eq(7L), eq(3L), eq("SIGNED"), any(), any(), anyString(), eq("CLOSED"), eq(true), isNull());
    }

    @Test
    void subscriptionFailureSchedulesRetryWithoutLeakingDetails() {
        var failed = new Kuaidi100(json, true, "key", "customer", URL, "x".repeat(32)) {
            @Override
            JsonNode post(String path, Map<String, String> fields) throws java.io.IOException {
                throw new java.io.IOException("sensitive upstream message");
            }
        };
        when(db.find(parcel)).thenReturn(bill);
        when(db.claim(bill, true)).thenReturn(1);
        new DatabaseLogistics(db, new IdGenerator(2), json, failed, null).refresh(parcel);
        verify(db).retry(eq(7L), eq(2L), argThat(message -> !message.contains("sensitive")));
    }

    @Test
    void correctionRequiresValidTailAndPersistsOnlyVerifiedSnapshot() {
        var missing = new Bill(7, "shunfeng", "SF123456", null, "UNAVAILABLE",
                0, null, null, null, null, null, "缺少寄件或收件电话尾号", 1);
        when(db.find(parcel)).thenReturn(missing);
        assertThat(service.trace(parcel).canCorrectPhone()).isTrue();
        for (var invalid : List.of("", "123", "12345", "123a")) {
            assertThatThrownBy(() -> service.correctPhone(parcel, invalid)).isInstanceOf(BizException.class);
        }
        verify(db, never()).claimCorrection(any());
        when(db.claimCorrection(missing)).thenReturn(1, 0);
        when(db.update(eq(7L), eq(2L), eq("SIGNED"), any(), any(), anyString(),
                eq("CLOSED"), eq(true), eq("1234"))).thenReturn(1);
        service.correctPhone(parcel, "1234");
        verify(db).shipments(7);
        assertThatThrownBy(() -> service.correctPhone(parcel, "1234")).isInstanceOf(BizException.class);
        when(db.find(parcel)).thenReturn(bill);
        assertThatThrownBy(() -> service.correctPhone(parcel, "1234")).isInstanceOf(BizException.class);
    }

    @Test
    void explicitPhoneMismatchPausesRetriesAndDoesNotSaveWrongTail() {
        var rejected = new Kuaidi100(json, true, "key", "customer", URL, "x".repeat(32)) {
            @Override
            JsonNode post(String path, Map<String, String> fields) {
                return json.readTree("{\"returnCode\":\"408\",\"message\":\"验证码错误\"}");
            }
        };
        var instance = new DatabaseLogistics(db, new IdGenerator(2), json, rejected, null);
        when(db.find(parcel)).thenReturn(bill);
        when(db.claim(bill, true)).thenReturn(1);
        instance.refresh(parcel);
        verify(db).requirePhone(eq(7L), eq(2L), contains("电话尾号"));
        var paused = new Bill(7, "zhongtong", "ZT123456", "1234", "UNAVAILABLE",
                0, null, null, null, null, null, "请核对寄件或收件电话尾号", 3);
        when(db.find(parcel)).thenReturn(paused);
        when(db.claimCorrection(paused)).thenReturn(1);
        instance.correctPhone(parcel, "0123");
        verify(db).requirePhone(eq(7L), eq(4L), contains("电话尾号"));
        verify(db, never()).update(anyLong(), anyLong(), any(), any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void disabledDoesNotQueueHistoricalShipmentsOrAcceptPushes() {
        var disabled = new Kuaidi100(json, false, "", "", "", "");
        var offline = new DatabaseLogistics(db, new IdGenerator(2), json, disabled, null);
        offline.register(parcel, "ORDER:1", "顺丰", "SF000002", "1234");
        assertThat(offline.callback(7, EVENT, "invalid")).isFalse();
        verifyNoInteractions(db);
    }
}
