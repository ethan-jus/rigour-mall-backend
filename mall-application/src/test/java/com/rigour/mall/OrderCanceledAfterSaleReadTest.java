package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

import com.rigour.mall.aftersale.api.OrderAfterSaleRead;
import com.rigour.mall.aftersale.api.OrderAfterSaleReads;
import com.rigour.mall.catalog.api.OrderCatalogReads;
import com.rigour.mall.catalog.api.OrderCatalogReference;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** 历史撤销没有新的写入口，只替换售后与当前主档的查询结果；订单、时间线和 HTTP 序列化沿用实际实现。 */
class OrderCanceledAfterSaleReadTest extends PaidReturnFixture {
    @MockitoBean OrderAfterSaleReads reads;
    @MockitoBean OrderCatalogReads catalog;

    @Test
    void canceledRequestStaysTerminalWhenTheBuyerReapplies() throws Exception {
        paidOrder();
        // 原成交行没有单位快照，主档即使能查到也不能据此显示当年的退换单位。
        when(catalog.references(anyList())).thenReturn(List.of(
                new OrderCatalogReference(1L, "CHECK-A", "CHECK-A", "标准装", "参考分类", "盒", null)));
        when(reads.byOrder(order)).thenReturn(List.of(request(1, "CANCELLED")));
        checkDetail(false);
        // 同一笔订单随后重新申请，即使反查旧单，也只有新申请属于进行中。
        when(reads.byOrder(order)).thenReturn(List.of(request(2, "PENDING_REVIEW"), request(1, "CANCELLED")));
        checkDetail(true);
    }

    private static OrderAfterSaleRead request(long id, String status) {
        return new OrderAfterSaleRead(id, "SH4510" + id, "EXCHANGE", status, "SALE", 45301L, 1,
                null, null, null, null, null, null);
    }

    private void checkDetail(boolean reapplied) throws Exception {
        for (String query : List.of("", "?focusAfterSaleNo=SH45101")) {
            var detail = admin.read("trade/orders/" + order + query);
            var requests = detail.get("afterSales");
            var old = requests.valueStream().filter(r -> "SH45101".equals(r.path("afterSaleNo").asString()))
                    .findFirst().orElseThrow();
            assertThat(old.get("status").asString()).isEqualTo("CANCELED");
            assertThat(old.get("stage").isNull()).isTrue();
            assertThat(old.get("result").isNull()).isTrue();
            var services = detail.at("/statusNodes/serviceSteps");
            assertThat(services.valueStream().filter(n -> "售后 SH45101".equals(n.get("title").asString()))
                    .findFirst().orElseThrow().get("status").asString()).isEqualTo("DONE");
            var current = services.valueStream().filter(n -> "CURRENT".equals(n.get("status").asString()))
                    .map(n -> n.get("title").asString()).toList();
            assertThat(current).isEqualTo(reapplied ? List.of("售后 SH45102") : List.of());
            var item = detail.get("items").valueStream().filter(i -> "45301".equals(i.get("orderItemId").asString()))
                    .findFirst().orElseThrow();
            assertThat(item.get("itemStatus").asString()).isEqualTo(reapplied ? "PENDING_AFTER_SALE" : "SIGNED");
            assertThat(item.get("saleUnitName").isNull()).isTrue();
            assertThat(item.get("exchangedQty").isNull()).isTrue();
        }
    }
}
