package com.rigour.mall.trade.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.rigour.mall.AdminHttpTestSupport;
import com.rigour.mall.OrderShipmentFixture;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.trade.api.OrderReadEvent;
import com.rigour.mall.trade.api.OrderReadLine;
import com.rigour.mall.trade.api.SignedGoods;
import com.rigour.mall.trade.api.TradeOrderAcceptances;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Acceptance;
import com.rigour.mall.trade.api.TradeOrderAcceptances.AcceptedLine;
import com.rigour.mall.trade.api.TradeOrderAcceptances.Mode;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.trade.api.TradeOrderShipments;
import com.rigour.mall.trade.api.TradeOrderShipments.Shipment;
import com.rigour.mall.trade.api.TradeOrderShipments.ShippedLine;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** 真实交易出库回写衔接三种签收来源，签收结果按交易查询接口和物理单据交叉核对。 */
class TradeAcceptanceWorkflowTest extends AdminHttpTestSupport {
    private static final Instant SHIPPED = Instant.parse("2025-01-03T06:00:00.123456Z");
    private static final Instant RECEIVED = SHIPPED.plusSeconds(900).plusNanos(789);
    private static final long EMPLOYEE = 560020012345678905L;
    private static final List<String> PROOFS = List.of("qa/order/2025/01/03/签收单.png", "qa/order/2025/01/03/photo.jpg");

    @Autowired TradeOrderShipments shipments;
    @Autowired TradeOrderAcceptances receipts;
    @Autowired TradeOrderReads reads;
    @Autowired SignedGoods signedGoods;
    @Autowired TransactionTemplate tx;

    @Test
    void buyerCanSignFirstBatchBeforeGiftShipsAndOnlyFinalDeliveryCompletesOrder() {
        long id = 82101L;
        String order = seed(id);
        ship(order, "SHIP-BUYER", SHIPPED, new ShippedLine("SALE", id, 3));
        var first = new Acceptance(order, "SHIP-BUYER", "RC-BUYER", Mode.BUYER_CONFIRM, id, RECEIVED,
                List.of(), List.of(new AcceptedLine("SALE", id, 3, 0)));
        assertThatThrownBy(() -> receipts.recordAcceptance(first)).isInstanceOf(IllegalTransactionStateException.class);
        reject(new Acceptance(order, "SHIP-BUYER", first.acceptanceNo(), first.acceptMode(), id + 10000, RECEIVED,
                null, first.lines()), ErrorCode.FORBIDDEN);
        assertThat(accept(first)).isTrue();
        check(id, order, "PARTIAL_SHIPPED", 3, 0, 1, null);
        assertThat(reads.events(id)).extracting(OrderReadEvent::operatorType, OrderReadEvent::operatorId, OrderReadEvent::occurredAt)
                .containsExactly(tuple("STAFF", EMPLOYEE, utc(SHIPPED)), tuple("CUSTOMER", id, utc(RECEIVED)));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_delivery_acceptance WHERE shipment_no='SHIP-BUYER' AND confirmer_id=?
                  AND created_by IS NULL AND updated_by IS NULL
                """, Integer.class, id)).isOne();
        ship(order, "SHIP-GIFT", SHIPPED.plusSeconds(1200), new ShippedLine("GIFT", id, 2));
        check(id, order, "SHIPPED", 3, 0, 1, null);
        var last = new Acceptance(order, "SHIP-GIFT", "RC-GIFT", Mode.LOGISTICS, null, RECEIVED.plusSeconds(1200),
                null, List.of(new AcceptedLine("GIFT", id, 2, 0)));
        assertThat(accept(last)).isTrue();
        assertThat(accept(first)).isFalse();
        assertThat(accept(last)).isFalse();
        check(id, order, "COMPLETED", 3, 2, 2, utc(last.acceptedAt()));
        assertThat(reads.events(id)).extracting(OrderReadEvent::toStatus, OrderReadEvent::operatorType)
                .containsExactly(tuple("PARTIAL_SHIPPED", "STAFF"), tuple("PARTIAL_SHIPPED", "CUSTOMER"),
                        tuple("SHIPPED", "STAFF"), tuple("COMPLETED", "SYSTEM"));
        assertThat(reads.acceptances(id)).hasSize(2);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(i.item_kind, ':', i.acceptance_no)
                FROM trade_delivery_acceptance_item i JOIN trade_delivery_acceptance a ON i.acceptance_no=a.acceptance_no
                WHERE a.order_no=? AND i.acceptance_id=a.id
                """, String.class, order)).containsExactlyInAnyOrder("SALE:RC-BUYER", "GIFT:RC-GIFT");
        reject(new Acceptance(order, "SHIP-GIFT", "RC-BUYER", Mode.LOGISTICS, null, last.acceptedAt(),
                null, last.lines()), ErrorCode.IDEMPOTENCY_KEY_REUSED);
        assertThat(signedGoods.lines(List.of(order))).extracting(SignedGoods.Line::itemKind, SignedGoods.Line::signedQty)
                .containsExactlyInAnyOrder(tuple("SALE", 3), tuple("GIFT", 2));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void staffEvidencePersistsOnlyPrivateKeysAndCannotReplaceOrDuplicateAReceipt(CapturedOutput output) {
        long id = 82102L;
        String order = seed(id);
        String ship = "SHIP-STAFF";
        dispatchAll(order, ship, id);
        var receipt = new Acceptance(order, ship, "RC-STAFF", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED, PROOFS, complete(id));
        assertThat(accept(receipt)).isTrue();
        assertThat(accept(new Acceptance(order, ship, "RC-STAFF", Mode.STAFF_PROOF, EMPLOYEE,
                RECEIVED.minusNanos(789), PROOFS.reversed(), complete(id).reversed()))).isFalse();
        check(id, order, "COMPLETED", 3, 2, 1, utc(RECEIVED));
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_delivery_acceptance
                WHERE shipment_no=? AND accept_mode='STAFF_PROOF' AND created_by=? AND updated_by=?
                  AND JSON_LENGTH(proof_keys_json)=2 AND proof_keys_json->>'$[0].file_key'=? AND proof_keys_json->>'$[0].url'=''
                  AND proof_keys_json->>'$[1].file_key'=? AND proof_keys_json->>'$[1].url'=''
                """, Integer.class, ship, EMPLOYEE, EMPLOYEE, PROOFS.getLast(), PROOFS.getFirst())).isOne();
        assertThat(reads.events(id).getLast().operatorType()).isEqualTo("STAFF");
        var conflict = ErrorCode.IDEMPOTENCY_KEY_REUSED;
        reject(new Acceptance(order, ship, "RC-STAFF", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED,
                List.of(PROOFS.getFirst()), complete(id)), conflict);
        reject(new Acceptance(order, ship, "RC-STAFF", Mode.STAFF_PROOF, EMPLOYEE + 1, RECEIVED, PROOFS, complete(id)), conflict);
        reject(new Acceptance(order, ship, "RC-STAFF", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED.plusSeconds(1), PROOFS, complete(id)), conflict);
        reject(new Acceptance(order, ship, "RC-STAFF", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED, PROOFS,
                List.of(new AcceptedLine("SALE", id, 2, 1), new AcceptedLine("GIFT", id, 2, 0))), conflict);
        reject(new Acceptance(order, ship, "RC-OTHER", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED, PROOFS, complete(id)), conflict);
        var log = output.getAll().lines().filter(line -> line.contains("recordAcceptance ")).toList();
        assertThat(log).anyMatch(line -> line.contains(order) && line.contains(ship) && line.contains("RC-STAFF") && line.contains("凭证数=2"))
                .anyMatch(line -> line.contains("RC-STAFF") && line.contains("新登记=false"))
                .anyMatch(line -> line.contains("RC-OTHER") && line.contains("IDEMPOTENCY_KEY_REUSED"));
        assertThat(String.join("\n", log)).doesNotContain(PROOFS.getFirst(), PROOFS.getLast());
        long otherId = 82103L;
        String other = seed(otherId);
        dispatchAll(other, "SHIP-OTHER", otherId);
        reject(new Acceptance(other, "SHIP-OTHER", "RC-STAFF", Mode.LOGISTICS, null, RECEIVED, null, complete(otherId)), conflict);
        check(otherId, other, "SHIPPED", 0, 0, 0, null);
        check(id, order, "COMPLETED", 3, 2, 1, utc(RECEIVED));
    }

    @Test
    void staffMustAccountForEverySaleAndGiftInTheRecordedBatch() {
        long id = 82107L;
        String order = seed(id);
        ship(order, "STAFF-FIRST", SHIPPED, new ShippedLine("SALE", id, 1));
        var first = new Acceptance(order, "STAFF-FIRST", "RC-PREV", Mode.BUYER_CONFIRM, id, RECEIVED, null,
                List.of(new AcceptedLine("SALE", id, 1, 0)));
        assertThat(accept(first)).isTrue();
        ship(order, "STAFF-LAST", SHIPPED.plusSeconds(1),
                new ShippedLine("SALE", id, 2), new ShippedLine("GIFT", id, 2));

        // 实购和赠品同号，任一行少报都应保留首批结果并拒绝本批登记。
        for (var lines : List.of(
                List.of(new AcceptedLine("SALE", id, 1, 0), new AcceptedLine("GIFT", id, 2, 0)),
                List.of(new AcceptedLine("SALE", id, 2, 0), new AcceptedLine("GIFT", id, 1, 0)))) {
            reject(new Acceptance(order, "STAFF-LAST", "RC-LAST", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED,
                    PROOFS, lines), ErrorCode.STATE_CONFLICT);
            check(id, order, "SHIPPED", 1, 0, 1, null);
        }

        var corrected = new Acceptance(order, "STAFF-LAST", "RC-LAST", Mode.STAFF_PROOF, EMPLOYEE, RECEIVED, PROOFS,
                List.of(new AcceptedLine("SALE", id, 2, 0), new AcceptedLine("GIFT", id, 1, 1)));
        assertThat(accept(corrected)).isTrue();
        assertThat(accept(corrected)).isFalse();
        check(id, order, "SHIPPED", 3, 1, 2, null);
        assertThat(reads.events(id).getLast().remark()).contains("拒收 1 件", "短收 0 件");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void shortDeliveryAndRejectedGiftsCannotCompleteOrderOrCountAsValidAcceptance(CapturedOutput output) {
        long id = 82104L;
        String order = seed(id);
        dispatchAll(order, "SHIP-ISSUE", id);
        var receipt = new Acceptance(order, "SHIP-ISSUE", "RC-ISSUE", Mode.LOGISTICS, null, RECEIVED, null,
                List.of(new AcceptedLine("SALE", id, 1, 0), new AcceptedLine("GIFT", id, 0, 2)));
        assertThat(accept(receipt)).isTrue();
        assertThat(accept(receipt)).isFalse();
        check(id, order, "SHIPPED", 1, 0, 1, null);
        assertThat(reads.acceptances(id)).isEmpty();
        // 整单仍有异常，但已验真的物流回执只有实签的一件可售后，短少、拒收和同 ID 的赠品均不计入。
        assertThat(signedGoods.lines(List.of(order))).extracting(SignedGoods.Line::itemKind,
                        SignedGoods.Line::signedQty, SignedGoods.Line::dispatched)
                .containsExactly(tuple("SALE", 1, 3));
        assertThat(reads.events(id).getLast().remark()).contains("实签 1 件", "拒收 2 件", "短收 2 件", "待异常处理");
        var log = output.getAll().lines().filter(line -> line.contains("recordAcceptance 订单签收回写")
                && line.contains(order) && line.contains("SHIP-ISSUE") && line.contains("RC-ISSUE")).toList();
        assertThat(log).singleElement().asString()
                .contains("SALE#82104 实签=1 拒收=0 短收=2", "GIFT#82104 实签=0 拒收=2 短收=0");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(item_kind, ':', accepted_qty, ':', rejected_qty, ':', short_qty)
                FROM trade_delivery_acceptance_item WHERE order_item_id=? ORDER BY item_kind
                """, String.class, id)).containsExactly("GIFT:0:2:0", "SALE:1:0:2");
    }

    @Test
    void unshippedWrongEarlyMissingAndExcessInputsFailAndCallerCanRollbackAllChanges() {
        long id = 82105L;
        String order = seed(id);
        String ship = "SHIP-INVALID";
        var valid = new Acceptance(order, ship, "RC-INVALID", Mode.LOGISTICS, null, RECEIVED, null, complete(id));
        reject(valid, ErrorCode.STATE_CONFLICT);
        dispatchAll(order, ship, id);
        reject(new Acceptance(order, ship, valid.acceptanceNo(), Mode.LOGISTICS, null, SHIPPED.minusNanos(1), null,
                complete(id)), ErrorCode.STATE_CONFLICT);
        for (var lines : List.of(List.of(new AcceptedLine("SALE", id, 3, 0)),
                List.of(new AcceptedLine("SALE", id + 1, 3, 0), new AcceptedLine("GIFT", id, 2, 0)),
                List.of(new AcceptedLine("SALE", id, 3, 0), new AcceptedLine("GIFT", id, 2, 1)),
                List.of(new AcceptedLine("SALE", id, Integer.MAX_VALUE, 1), new AcceptedLine("GIFT", id, 2, 0)))) {
            reject(new Acceptance(order, ship, valid.acceptanceNo(), Mode.LOGISTICS, null, RECEIVED, null, lines),
                    ErrorCode.STATE_CONFLICT);
        }
        jdbc.update("UPDATE trade_order_gift SET deleted=1 WHERE id=?", id);
        reject(valid, ErrorCode.STATE_CONFLICT);
        jdbc.update("UPDATE trade_order_gift SET deleted=0 WHERE id=?", id);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            assertThat(receipts.recordAcceptance(valid)).isTrue();
            check(id, order, "COMPLETED", 3, 2, 1, utc(RECEIVED));
            throw new IllegalStateException("测试同事务回滚");
        })).isInstanceOf(IllegalStateException.class).hasMessage("测试同事务回滚");
        check(id, order, "SHIPPED", 0, 0, 0, null);
        assertThat(reads.events(id)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_delivery_acceptance_item WHERE order_item_id=?",
                Integer.class, id)).isZero();
        assertThat(accept(valid)).isTrue();
        check(id, order, "COMPLETED", 3, 2, 1, utc(RECEIVED));
    }

    @Test
    void outOfOrderCallbacksUseLastActualAcceptanceTimeForCompletion() {
        long id = 82106L;
        String order = seed(id);
        ship(order, "SHIP-FIRST", SHIPPED, new ShippedLine("SALE", id, 1), new ShippedLine("GIFT", id, 1));
        ship(order, "SHIP-SECOND", SHIPPED.plusSeconds(1), new ShippedLine("SALE", id, 2), new ShippedLine("GIFT", id, 1));
        var later = new Acceptance(order, "SHIP-SECOND", "RC-SECOND", Mode.LOGISTICS, null, RECEIVED, null,
                List.of(new AcceptedLine("SALE", id, 2, 0), new AcceptedLine("GIFT", id, 1, 0)));
        var earlier = new Acceptance(order, "SHIP-FIRST", "RC-FIRST", Mode.LOGISTICS, null, SHIPPED, null,
                List.of(new AcceptedLine("SALE", id, 1, 0), new AcceptedLine("GIFT", id, 1, 0)));
        assertThat(accept(later)).isTrue();
        check(id, order, "SHIPPED", 2, 1, 1, null);
        assertThat(accept(earlier)).isTrue();
        check(id, order, "COMPLETED", 3, 2, 2, utc(RECEIVED));
        assertThat(reads.events(id).getLast().occurredAt()).isEqualTo(utc(RECEIVED));
        assertThat(reads.events(id).getLast().toStatus()).isEqualTo("COMPLETED");
    }

    private String seed(long id) {
        String order = "DD" + id;
        String user = "QA-BUYER-" + id;
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name) VALUES (?,?,'签收买家')", id, user);
        jdbc.update("INSERT INTO identity_user(id,user_no,display_name) VALUES (?,?,'其他买家')", id + 10000, "OTHER-" + id);
        jdbc.update("""
                INSERT INTO trade_order (id,order_no,order_type,pay_mode,user_no,goods_amount,discount_amount,
                                         payable_amount,status,created_at)
                VALUES (?,?,'PERSONAL','CASH',?,30,0,30,'TO_SHIP','2025-01-03 01:00:00')
                """, id, order, user);
        jdbc.update("""
                INSERT INTO trade_order_item (id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                                              sku_spec_snapshot,ordered_qty,shipped_qty,accepted_qty,unit_price,line_payable_amount)
                VALUES (?,?,'SAL82100','QA-PRODUCT','QA-SKU','签收测试用球','绿色',3,0,0,10,30)
                """, id, order);
        jdbc.update("""
                INSERT INTO trade_order_gift (id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty,delivered_qty)
                VALUES (?,?,'QA-GIFT-RULE','QA-GIFT-SKU','签收测试赠品',2,0)
                """, id, order);
        return order;
    }

    private void dispatchAll(String order, String shipment, long id) {
        ship(order, shipment, SHIPPED, new ShippedLine("SALE", id, 3), new ShippedLine("GIFT", id, 2));
    }

    private void ship(String order, String shipment, Instant at, ShippedLine... lines) {
        var actual = new Shipment(order, shipment, at, EMPLOYEE, List.of(lines));
        tx.executeWithoutResult(s -> {
            OrderShipmentFixture.save(jdbc, actual, "QA-ACCEPT-WH");
            shipments.recordShipment(actual);
        });
    }

    private List<AcceptedLine> complete(long id) {
        return List.of(new AcceptedLine("SALE", id, 3, 0), new AcceptedLine("GIFT", id, 2, 0));
    }

    private boolean accept(Acceptance receipt) {
        return Boolean.TRUE.equals(tx.execute(status -> receipts.recordAcceptance(receipt)));
    }

    private void reject(Acceptance receipt, ErrorCode error) {
        assertThatThrownBy(() -> accept(receipt)).isInstanceOfSatisfying(BizException.class, ex ->
                assertThat(ex.errorCode()).isEqualTo(error));
    }

    private static LocalDateTime utc(Instant time) {
        return LocalDateTime.ofInstant(time.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }

    private void check(long id, String order, String state, int sold, int gifts, int count, LocalDateTime completedAt) {
        var head = reads.find(order);
        assertThat(head.workflowStatus().name()).isEqualTo(state);
        assertThat(head.completedAt()).isEqualTo(completedAt);
        assertThat(reads.lines(id)).extracting(OrderReadLine::itemKind, OrderReadLine::id, OrderReadLine::acceptedQty)
                .containsExactly(tuple("SALE", id, sold), tuple("GIFT", id, gifts));
        assertThat(jdbc.queryForObject("SELECT accepted_qty FROM trade_order_item WHERE id=?", Integer.class, id)).isEqualTo(sold);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_delivery_acceptance WHERE order_no=?",
                Integer.class, order)).isEqualTo(count);
    }
}
