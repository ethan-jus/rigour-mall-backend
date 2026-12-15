package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;

import com.rigour.mall.usecase.dictionary.SystemDictionaries;
import java.util.ArrayList;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

/** 真实 HTTP、MySQL 迁移和授权。所有测试写入仅发生在该测试类独立的容器内。 */
@ExtendWith(OutputCaptureExtension.class)
class AdminOrderDictionaryWorkflowTest extends AdminHttpTestSupport {
    private static final String PATH = "system/dicts?codes=";

    @Autowired SystemDictionaries dictionaries;

    @Test
    void ordersRequirePageAccessAndUseSameActiveLabelsAsExport(CapturedOutput logs) throws Exception {
        var admin = new Browser();
        String codes = "trade_order_status,trade_order_pay_mode,trade_order_payment_status,trade_order_item_status";
        assertThat(admin.get(PATH + codes).statusCode()).isEqualTo(401);
        admin.login("developer", BOOTSTRAP, 200);
        var response = admin.get(PATH + codes + ",trade_order_status,missing_type");
        assertThat(response.statusCode()).isEqualTo(200);
        String trace = response.headers().firstValue("X-Trace-Id").orElseThrow();
        assertThat(logs.getOut()).contains("查询后台字典入参 traceId=" + trace, "查询后台字典出参 traceId=" + trace,
                "trade_order_item_status", "AFTER_SALE_COMPLETED");
        JsonNode result = json.readTree(response.body());
        assertThat(result.size()).isEqualTo(5);
        assertThat(result.get("missing_type").size()).isZero();
        verify(result, "trade_order_status", "PENDING_OUTBOUND=待出库", "PARTIAL_OUTBOUND=部分出库",
                "PENDING_SIGN=待签收", "COMPLETED=已完成");
        verify(result, "trade_order_pay_mode", "CASH=现金支付", "CREDIT=账期支付");
        verify(result, "trade_order_payment_status", "UNPAID=待支付", "PAID=已支付", "CANCELED=已取消");
        verify(result, "trade_order_item_status", "PENDING_OUTBOUND=待出库", "PENDING_SIGN=待签收",
                "SIGNED=已签收", "PENDING_AFTER_SALE=待售后", "AFTER_SALE_COMPLETED=已售后");

        admin.write("POST", "system/accounts", account("dict-finance", 1L, "FINANCE"), 201);
        var finance = new Browser();
        finance.login("dict-finance", EMPLOYEE_PASSWORD, 200);
        assertThat(finance.get(PATH + "product_unit,TRADE_ORDER_STATUS").statusCode()).isEqualTo(403);
        assertThat(finance.read(PATH + "product_unit").get("product_unit").size()).isPositive();
        assertThat(admin.get(PATH).statusCode()).isEqualTo(400);
        assertThat(admin.get(PATH + "trade_order_status%0D%0Ainvalid").statusCode()).isEqualTo(400);
        String overLimit = IntStream.range(0, 31).mapToObj(i -> "dict_" + i).collect(Collectors.joining(","));
        assertThat(admin.get(PATH + overLimit).statusCode()).isEqualTo(400);

        // 模拟停用、逻辑删除和类型编号与编码不一致的历史脏数据。
        jdbc.update("UPDATE sys_dict_type SET enabled=0 WHERE id=110");
        jdbc.update("UPDATE sys_dict_type SET deleted=1 WHERE id=111");
        jdbc.update("UPDATE sys_dict_item SET enabled=0 WHERE id=11202");
        jdbc.update("UPDATE sys_dict_item SET deleted=1 WHERE id=11305");
        jdbc.update("UPDATE sys_dict_item SET dict_code='trade_order_item_status' WHERE id=11203");
        var filtered = admin.read(PATH + codes);
        verify(filtered, "trade_order_status");
        verify(filtered, "trade_order_pay_mode");
        verify(filtered, "trade_order_payment_status", "UNPAID=待支付");
        verify(filtered, "trade_order_item_status", "PENDING_OUTBOUND=待出库", "PENDING_SIGN=待签收",
                "SIGNED=已签收", "PENDING_AFTER_SALE=待售后");
        var labels = dictionaries.orderLabels();
        assertThat(labels.get("trade_order_status")).isEmpty();
        assertThat(labels.get("trade_order_payment_status")).containsOnlyKeys("UNPAID");
        assertThat(labels.get("trade_order_item_status")).containsEntry("SIGNED", "已签收")
                .doesNotContainKeys("AFTER_SALE_COMPLETED", "CANCELED");
    }

    @Test
    void preservesCartUniquenessAndClarifiesOriginalAmount() {
        assertThat(jdbc.queryForList("""
                SELECT column_name FROM information_schema.statistics
                WHERE table_schema=DATABASE() AND table_name='trade_cart_item'
                  AND index_name='uk_cart_user_club_sku' AND non_unique=0 ORDER BY seq_in_index
                """, String.class)).containsExactly("user_no", "club_code", "sku_code");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE()
                  AND table_name='trade_cart_item' AND index_name='idx_trade_cart_item_user_no'
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                SELECT column_comment FROM information_schema.columns WHERE table_schema=DATABASE()
                  AND table_name='trade_order_price_version' AND column_name='original_amount'
                """, String.class)).isEqualTo("商品折前总额（不含运费）");
    }

    private static void verify(JsonNode groups, String type, String... expected) {
        var actual = new ArrayList<String>();
        for (var option : groups.get(type)) {
            actual.add(option.get("code").asString() + "=" + option.get("label").asString());
            assertThat(option.get("sortOrder").asInt()).isEqualTo(actual.size() * 10);
        }
        assertThat(actual).containsExactly(expected);
    }
}
