package com.rigour.mall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import com.rigour.mall.finance.api.invoice.FinanceInvoices;
import com.rigour.mall.finance.api.invoice.InvoiceSource;
import com.rigour.mall.integration.cos.FinanceObjectStorage;
import com.rigour.mall.usecase.finance.InvoiceBlockReason;
import com.rigour.mall.usecase.finance.ledger.CashPaymentRecovery;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** 真实 HTTP、MySQL 和 Redis 会话；仅替换外部私桶，核验最终取出的对象键。 */
@TestPropertySource(properties = {"mall.finance.cash.recovery.enabled=true", "mall.finance.cash.recovery.since=2020-01-01T00:00:00Z"})
class MiniInvoiceWorkflowTest extends AdminHttpTestSupport {
    private static final String BASE = "/api/mini/v1/finance/invoices";
    private final HttpClient http = HttpClient.newHttpClient();
    @Autowired StringRedisTemplate tokens;
    @Autowired FinanceInvoices invoices;
    @Autowired CashPaymentRecovery recovery;
    @Autowired TransactionTemplate transactions;
    @MockitoBean FinanceObjectStorage storage;

    @Test
    void onlyApplicantSeesSeparateOrderRequestsAndCurrentUnreversedOriginal() throws Exception {
        jdbc.update("""
                INSERT INTO identity_user(id,user_no,display_name,status)
                VALUES (3920,'MINI-INV-A','门店负责人','ACTIVE'), (3921,'MINI-INV-B','同店店长','ACTIVE')
                """);
        String member = token(3920);
        String other = token(3921);
        seedOrder(3922, "MINI-INV-A");
        seedOrder(3923, "MINI-INV-A");
        seedOrder(3924, "MINI-INV-A");
        seedOrder(3925, "MINI-INV-B");
        jdbc.update("""
                INSERT INTO trade_order_item(id,order_no,sale_product_no,product_code,sku_code,spu_name_snapshot,
                    sku_spec_snapshot,ordered_qty,unit_price,line_payable_amount,base_unit_snapshot)
                VALUES (39220,'DD3922','SAL39220','QA-A','SKU-A','原商品','标准装',3,60,180,'套')
                """);
        jdbc.update("""
                INSERT INTO trade_order_gift(id,order_no,rule_no,sku_code,gift_name_snapshot,planned_qty)
                VALUES (39220,'DD3922','QA-RULE','SKU-B','原赠品',2)
                """);
        recovery.retry();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_receipt WHERE created_by IS NULL", Long.class)).isEqualTo(4);
        // 即使已有核销数据，未付款的订单状态也不得被直接申请接口绕过。
        jdbc.update("UPDATE trade_order SET status='PENDING_PAY',paid_at=NULL WHERE order_no='DD3922'");
        checkListInvoice(member, "DD3922", "NOT_APPLIED", false);
        String reason = "订单尚未确认付款，请在支付成功并全部签收后申请开票";
        assertThat(orderDetail(member, "DD3922").path("invoiceBlockReason").asString()).isEqualTo(reason);
        assertThat(apply(member, List.of("DD3922"), 409)).isEqualTo(reason);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM finance_invoice_order WHERE order_no='DD3922'",
                Long.class)).isZero();
        jdbc.update("UPDATE trade_order SET status='TO_SHIP',paid_at=UTC_TIMESTAMP(6) WHERE order_no='DD3922'");
        assertThat(apply(member, List.of("DD3922"), 409))
                .isEqualTo("订单尚未全部签收，请在全部商品签收后申请开票");
        seedOrder(3926, "MINI-INV-A");
        jdbc.update("UPDATE trade_order SET pay_mode='CREDIT' WHERE order_no='DD3926'");
        assertThat(apply(member, List.of("DD3926"), 409))
                .isEqualTo("财务尚未确认全额收款，请在收款确认后申请开票");
        jdbc.update("UPDATE trade_order SET status='COMPLETED', completed_at=UTC_TIMESTAMP(6) WHERE order_no='DD3922'");
        assertThat(get(null, "", 401).path("detail").asString()).isEqualTo("请先登录小程序");
        assertThat(get(member, "?size=abc", 400).at("/errors/0/field").asString()).isEqualTo("size");
        assertThat(get(member, "?status=INVALID", 400).path("detail").asString()).isEqualTo("状态格式不正确，请核对后重试");
        get(member, "?status=NOT_APPLIED", 400);
        get(member, "?size=101", 400);
        get(member, "?page=0", 400);
        assertThat(get(member, "", 200).path("total").asInt()).isZero();

        get(null, "/candidates", 401);
        get(member, "/candidates?page=0", 400);
        get(member, "/candidates?size=101", 400);
        // 完成状态不能代替赠品签收回执。无回执、仅实购、短收三种情况均不放行。
        assertGiftReceiptsRequired(member);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance(id,order_no,shipment_no,acceptance_no,accept_mode,confirmer_id,accepted_at)
                VALUES (39221,'DD3922','SHIP39221','YS39221','BUYER_CONFIRM',3920,UTC_TIMESTAMP()-INTERVAL 30 SECOND),
                       (39222,'DD3922','SHIP39222','YS39222','BUYER_CONFIRM',3920,UTC_TIMESTAMP()-INTERVAL 10 SECOND)
                """);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance_item(id,acceptance_id,order_item_id,item_kind,accepted_qty)
                VALUES (39221,39221,39220,'SALE',2),(39222,39222,39220,'SALE',1)
                """);
        assertGiftReceiptsRequired(member);
        jdbc.update("""
                INSERT INTO trade_delivery_acceptance_item(id,acceptance_id,order_item_id,item_kind,accepted_qty)
                VALUES (39223,39222,39220,'GIFT',2)
                """);
        var candidates = get(member, "/candidates?size=2&page=1", 200);
        assertThat(candidates.path("total").asInt()).isEqualTo(3);
        assertThat(candidates.path("items").size()).isEqualTo(2);
        assertThat(candidates.toString()).doesNotContain("DD3925", "DD3926");
        var tail = get(member, "/candidates?size=2&page=2", 200);
        assertThat(tail.path("items").size()).isOne();
        assertThat(tail.at("/items/0/orderNo").asString()).isEqualTo("DD3922");
        assertThat(tail.at("/items/0/availableAmount").asInt()).isEqualTo(180);
        assertThat(tail.at("/items/0/products/0/baseUnit").asString()).isEqualTo("套");
        assertThat(tail.at("/items/0/products/0/saleProductNo").asString()).isEqualTo("SAL39220");
        assertThat(tail.at("/items/0/products/1/itemKind").asString()).isEqualTo("GIFT");
        assertThat(tail.at("/items/0/products/1/saleProductNo").isNull()).isTrue();
        assertThat(canApply(member, "DD3922")).isTrue();
        var signed = jdbc.queryForObject("SELECT accepted_at FROM trade_delivery_acceptance WHERE id=39222",
                java.time.LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC);
        assertThat(java.time.Instant.parse(tail.at("/items/0/acceptedAt").asString())).isEqualTo(signed);
        jdbc.update("UPDATE trade_delivery_acceptance_item SET short_qty=1 WHERE id=39223");
        assertGiftReceiptsRequired(member);
        jdbc.update("UPDATE trade_delivery_acceptance_item SET short_qty=0 WHERE id=39223");
        assertThat(get(other, "/candidates?userNo=MINI-INV-A", 200).at("/items/0/orderNo").asString()).isEqualTo("DD3925");

        // 同一人、同一家俱乐部、同金额且均满足开票条件，仍须逐单申请。重复订单号不能去重后受理。
        var pair = List.of("DD3922", "DD3923");
        var key = UUID.randomUUID().toString();
        assertThat(apply(member, List.of(), 400, key)).isEqualTo("请选择需要开票的订单");
        for (var malformed : List.of("DD3922!", "DD3922,DD3923", "D".repeat(33))) {
            assertThat(apply(member, List.of(malformed), 400, key)).isEqualTo("请选择一笔有效订单");
        }
        for (var invalid : List.of(pair, List.of("DD3922", "DD3922"))) {
            assertThat(apply(member, invalid, 400, key)).isEqualTo("每张发票只能关联一个订单，请分开申请");
            assertThat(get(member, "", 200).path("total").asInt()).isZero();
            assertThat(invoices.reserved(pair, null)).isEmpty();
            for (var orderNo : pair) {
                var available = orderDetail(member, orderNo);
                assertThat(available.path("canApplyInvoice").asBoolean()).isTrue();
                assertThat(available.path("availableInvoiceAmount").asInt()).isEqualTo(180);
            }
        }
        // 单笔收款错归属仍应拒绝。
        jdbc.update("UPDATE finance_receipt SET club_code='CL-OTHER' WHERE bank_serial_no='WX-MI3923'");
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.CASH);
        assertThat(get(member, "", 200).path("total").asInt()).isZero();
        jdbc.update("UPDATE finance_receipt SET club_code='CL-INV' WHERE bank_serial_no='WX-MI3923'");
        // 无效请求不消耗提交键。成功重放须返回原申请，不能占用另一笔订单。
        checkListInvoice(member, "DD3922", "NOT_APPLIED", true);
        String first = apply(member, List.of("DD3922"), 200, key);
        checkListInvoice(member, "DD3922", "PENDING", false);
        assertThat(apply(member, List.of("DD3922"), 409)).isEqualTo("该订单已申请开票，请勿重复申请");
        assertThat(apply(member, List.of("DD3922"), 200, key)).isEqualTo(first);
        assertThat(apply(member, pair, 400, key)).isEqualTo("每张发票只能关联一个订单，请分开申请");
        assertThat(canApply(member, "DD3922")).isFalse();
        assertThat(canApply(member)).isTrue();
        assertThat(invoices.reserved(pair, null)).singleElement().satisfies(row -> {
            assertThat(row.orderNo()).isEqualTo("DD3922");
            assertThat(row.amount()).isEqualByComparingTo("180.00");
        });
        var item = get(member, "?status=PENDING", 200).at("/items/0");
        assertThat(item.path("requestNo").asString()).isEqualTo(first);
        assertThat(item.path("orderNos").size()).isOne();
        assertThat(item.at("/orderNos/0").asString()).isEqualTo("DD3922");
        assertThat(item.path("totalAmount").asInt()).isEqualTo(180);
        assertThat(item.toString()).doesNotContain("taxNo", "receiveEmail", "fileRef");
        var firstDetail = get(member, "/" + first, 200);
        assertThat(firstDetail.path("orders").size()).isOne();
        assertThat(firstDetail.at("/orders/0/quantity").asInt()).isEqualTo(3);
        assertThat(firstDetail.at("/orders/0/products")).isEqualTo(tail.at("/items/0/products"));
        String no = apply(member, List.of("DD3923"));
        assertThat(no).isNotEqualTo(first);
        assertThat(get(member, "?status=PENDING", 200).path("total").asInt()).isEqualTo(2);
        String path = "/" + no;
        var detail = get(member, path, 200);
        assertThat(detail.at("/invoice/status").asString()).isEqualTo("PENDING");
        assertThat(detail.at("/invoice/totalAmount").asInt()).isEqualTo(180);
        assertThat(detail.path("orders").size()).isOne();
        assertThat(detail.at("/orders/0/orderNo").asString()).isEqualTo("DD3923");
        assertThat(invoices.reserved(pair, null)).extracting(row -> row.orderNo())
                .containsExactlyInAnyOrder("DD3922", "DD3923");
        assertThat(canApply(member)).isFalse();
        // 历史部分占用仍然是已有申请。列表、详情、候选和提交均须拦截。
        jdbc.update("UPDATE finance_invoice_order SET applied_amount=120 WHERE request_no=? AND order_no='DD3923'", no);
        jdbc.update("UPDATE finance_invoice_request SET total_amount=120 WHERE request_no=?", no);
        assertThat(canApply(member)).isFalse();
        checkListInvoice(member, "DD3923", "PENDING", false);
        assertThat(get(member, "/candidates", 200).path("total").asInt()).isOne();
        jdbc.update("UPDATE finance_invoice_request SET user_no='MINI-INV-B' WHERE request_no=?", no);
        var wrongOwner = orderDetail(member, "DD3923");
        assertThat(wrongOwner.path("invoiceRequestNo").isNull()).isTrue();
        assertThat(wrongOwner.path("canApplyInvoice").asBoolean()).isFalse();
        assertThat(get(member, "/candidates", 200).path("total").asInt()).isOne();
        assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.ALLOCATION);
        get(other, path, 404);
        jdbc.update("UPDATE finance_invoice_request SET user_no='MINI-INV-A' WHERE request_no=?", no);
        assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.NO_BALANCE);
        assertThat(canApply(member)).isFalse();
        jdbc.update("UPDATE finance_invoice_order SET applied_amount=180 WHERE request_no=? AND order_no='DD3923'", no);
        jdbc.update("UPDATE finance_invoice_request SET total_amount=180 WHERE request_no=?", no);
        assertThat(get(member, "/candidates", 200).path("total").asInt()).isOne();
        assertThat(get(member, "/candidates", 200).at("/items/0/orderNo").asString()).isEqualTo("DD3924");
        assertThat(detail.at("/orders/0/amount").asInt()).isEqualTo(180);
        assertThat(detail.at("/history/0/eventType").asString()).isEqualTo("SUBMIT");
        assertThat(detail.path("receiveEmail").asString()).isEqualTo("finance@example.test");
        get(member, path + "/original", 404);
        get(other, path, 404);
        assertThat(get(other, "?userNo=MINI-INV-A", 200).path("total").asInt()).isZero();

        // 撤销第一张申请只释放 DD3922，第二张仍保留完整额度。
        transactions.executeWithoutResult(tx -> invoices.cancel(invoices.find(first), 3901));
        get(member, "/" + first, 404);
        checkListInvoice(member, "DD3922", "NOT_APPLIED", true);
        assertThat(canApply(member, "DD3922")).isTrue();
        assertThat(canApply(member)).isFalse();
        assertThat(invoices.reserved(List.of("DD3922"), null)).isEmpty();
        assertThat(invoices.reserved(List.of("DD3923"), null)).singleElement().satisfies(held -> {
            assertThat(held.amount()).isEqualByComparingTo("180.00");
            assertThat(held.allocationValid()).isTrue();
        });
        assertThat(invoices.reserved(List.of("DD3923"), no)).isEmpty();
        transactions.executeWithoutResult(tx -> invoices.issue(invoices.find(no), invoices.allocations(List.of(no)),
                source("old"), 3901));
        transactions.executeWithoutResult(tx -> invoices.replace(invoices.find(no), source("new"), 3901));
        checkListInvoice(member, "DD3923", "ISSUED", false);
        assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.NO_BALANCE);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO finance_invoice_document(id,request_no,invoice_no,doc_type,status,amount)
                VALUES (3983,?,'FP3983','BLUE','ISSUED',180)
                """, no)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class)
                .hasMessageContaining("uk_invoice_issued_blue_request");
        jdbc.update("""
                INSERT INTO finance_invoice_document(id,request_no,invoice_no,doc_type,status,amount,deleted)
                VALUES (3983,?,'FP3983','BLUE','ISSUED',180,1)
                """, no);
        String pending = apply(member, List.of("DD3924"));
        jdbc.update("UPDATE finance_invoice_order SET applied_amount=179.99 WHERE request_no=?", pending);
        var safe = get(member, "?size=1", 200);
        assertThat(safe.path("total").asInt()).isOne();
        assertThat(safe.at("/items/0/requestNo").asString()).isEqualTo(no);
        get(member, "/" + pending, 404);
        assertThat(canApply(member, "DD3924")).isFalse();
        assertThat(apply(member, List.of("DD3924"), 409)).isEqualTo(InvoiceBlockReason.ALLOCATION);
        jdbc.update("UPDATE finance_invoice_order SET applied_amount=180 WHERE request_no=?", pending);
        jdbc.update("UPDATE trade_order SET club_code='CL-OTHER' WHERE order_no='DD3923'");
        assertThat(get(member, "", 200).path("total").asInt()).isOne();
        get(member, path, 404);
        get(member, path + "/original", 404);
        jdbc.update("UPDATE trade_order SET club_code='CL-INV' WHERE order_no='DD3923'");
        String foreign = apply(other, List.of("DD3925"));
        // 按实际入库时间及主键独立核对，不能把请求发起先后当成数据库的创建时间。
        var expectedOrder = jdbc.queryForList("""
                SELECT request_no FROM finance_invoice_request
                WHERE request_no IN (?, ?) ORDER BY created_at DESC, id DESC
                """, String.class, no, pending);
        var pageOne = get(member, "?size=1&page=1", 200);
        var second = get(member, "?size=1&page=2", 200);
        assertThat(pageOne.path("total").asInt()).isEqualTo(2);
        assertThat(second.path("total").asInt()).isEqualTo(2);
        assertThat(expectedOrder).containsExactlyInAnyOrder(no, pending);
        assertThat(List.of(pageOne.at("/items/0/requestNo").asString(), second.at("/items/0/requestNo").asString()))
                .containsExactlyElementsOf(expectedOrder);
        assertThat(get(member, "?status=PENDING", 200).at("/items/0/requestNo").asString()).isEqualTo(pending);
        var issued = get(member, "?status=ISSUED", 200);
        assertThat(issued.path("total").asInt()).isOne();
        assertThat(issued.toString()).doesNotContain(foreign, "old", "file_key", "FP3979");
        var current = get(member, path, 200);
        assertThat(current.at("/invoice/hasFile").asBoolean()).isTrue();
        assertThat(current.at("/invoice/invoiceNo").asString()).isEqualTo("new-number");
        assertThat(current.at("/invoice/issuedAt").isNull()).isTrue();
        assertThat(current.path("fileName").asString()).isEqualTo("new.pdf");
        assertThat(current.path("fileSize").asInt()).isEqualTo(3);
        assertThat(current.path("contentType").asString()).isEqualTo("application/pdf");
        assertThat(current.path("history").size()).isEqualTo(3);
        assertThat(current.toString()).doesNotContain("old", "file_key", "operator", "remark", "FP3979");
        assertThat(get(other, path + "/original", 404).path("detail").asString()).isEqualTo("开票申请不存在或无权查看");
        get(member, "/" + foreign, 404);
        verifyNoInteractions(storage);
        doAnswer(call -> {
            call.getArgument(1, OutputStream.class).write(new byte[]{1, 2, 3});
            return null;
        }).when(storage).download(eq("invoice/new.pdf"), any());
        var downloaded = read(member, path + "/original?versionNo=1");
        assertThat(downloaded.statusCode()).isEqualTo(200);
        assertThat(downloaded.headers().firstValue("Content-Type")).contains("application/pdf");
        assertThat(downloaded.headers().firstValue("Cache-Control")).contains("private, no-store");
        assertThat(downloaded.body()).containsExactly(1, 2, 3);
        verify(storage).download(eq("invoice/new.pdf"), any());

        jdbc.update("UPDATE finance_invoice_file_version SET deleted=1 WHERE invoice_no='FP3979' AND is_current=1");
        var missing = get(member, path, 200);
        assertThat(missing.at("/invoice/status").asString()).isEqualTo("ISSUED");
        assertThat(missing.at("/invoice/hasFile").asBoolean()).isFalse();
        get(member, path + "/original", 404);
        jdbc.update("UPDATE finance_invoice_file_version SET deleted=0 WHERE invoice_no='FP3979' AND is_current=1");
        // 历史蓝票缺少分摊、分摊与申请相差一分或分摊重复，均不能释放这笔申请或重开。
        jdbc.update("UPDATE finance_invoice_document_order SET deleted=1 WHERE invoice_no='FP3979' AND order_no='DD3923'");
        assertInvalidAllocation(member);
        jdbc.update("UPDATE finance_invoice_document_order SET deleted=0,allocated_amount=179.99 WHERE invoice_no='FP3979' AND order_no='DD3923'");
        assertInvalidAllocation(member);
        jdbc.update("UPDATE finance_invoice_document_order SET allocated_amount=180 WHERE invoice_no='FP3979' AND order_no='DD3923'");
        jdbc.update("""
                INSERT INTO finance_invoice_document_order(id,invoice_no,order_no,allocated_amount)
                VALUES (3982,'FP3979','DD3923',180)
                """);
        assertInvalidAllocation(member);
        jdbc.update("UPDATE finance_invoice_document_order SET deleted=1 WHERE id=3982");
        // 原申请分摊断链，但有效蓝票仍记载本单，不能再次开具。
        jdbc.update("UPDATE finance_invoice_order SET deleted=1 WHERE request_no=? AND order_no='DD3923'", no);
        assertInvalidAllocation(member);
        assertThat(get(member, "", 200).path("total").asInt()).isOne();
        get(member, path, 404);
        get(member, path + "/original", 404);
        jdbc.update("UPDATE finance_invoice_order SET deleted=0 WHERE request_no=? AND order_no='DD3923'", no);
        // 模拟票务同步中断。蓝票没有关联到申请、已软删或先标已红冲时不展示，也不允许重复开票。
        jdbc.update("UPDATE finance_invoice_document SET request_no='KP3990' WHERE invoice_no='FP3979'");
        assertHiddenReservation(member, no);
        jdbc.update("UPDATE finance_invoice_document SET request_no=?,deleted=1 WHERE invoice_no='FP3979'", no);
        assertHiddenReservation(member, no);
        jdbc.update("UPDATE finance_invoice_document SET deleted=0,status='RED_REVERSED' WHERE invoice_no='FP3979'");
        assertHiddenReservation(member, no);
        // 模拟异步红冲先回写了蓝票状态。申请状态滞后也不能当作没有占用。
        for (String stage : List.of("PENDING", "NEED_SUPPLEMENT")) {
            jdbc.update("UPDATE finance_invoice_request SET status=? WHERE request_no=?", stage, no);
            assertHiddenReservation(member, no);
        }
        jdbc.update("UPDATE finance_invoice_request SET status='ISSUED' WHERE request_no=?", no);
        jdbc.update("UPDATE finance_invoice_document SET status='ISSUED' WHERE invoice_no='FP3979'");
        verifyReversal(member, no, foreign);
        get(member, path, 404);
        get(member, path + "/original", 404);
        assertThat(get(member, "?status=ISSUED", 200).path("total").asInt()).isZero();
        transactions.executeWithoutResult(tx -> invoices.cancel(invoices.find(pending), 3901));
        get(member, "/" + pending, 404);
        assertThat(get(member, "", 200).path("items").isEmpty()).isTrue();
        verifyNoMoreInteractions(storage);
        verifyNetInvoice(member);
        verifyCreditInvoice(member);
        verifyClosedCashRecovery();
    }

    /** 已注销的应收不应阻止迟到款进入核对，也不能触发放行、核销或派仓。 */
    private void verifyClosedCashRecovery() {
        transactions.executeWithoutResult(status -> {
            for (int id : List.of(3961, 3962, 3963, 3964, 3965)) seedOrder(id, "MINI-INV-A");
            jdbc.update("""
                    UPDATE trade_order SET status=IF(id=3961, 'CANCELLED', 'CLOSED'), paid_at=NULL,
                        deleted=IF(id=3965, 1, 0), pay_mode=IF(id=3963, 'CREDIT', 'CASH') WHERE id BETWEEN 3961 AND 3965
                    """);
            jdbc.update("UPDATE finance_receivable SET deleted=1,status='CLOSED' WHERE id BETWEEN 3961 AND 3965");
            jdbc.update("UPDATE finance_payment_txn SET status='PENDING' WHERE id=3964");
        });
        recovery.reviewClosed();
        recovery.reviewClosed();
        assertThat(jdbc.queryForList("""
                SELECT request_key FROM trade_order_admin_request WHERE action_code='REVIEW_CLOSED_PAYMENT'
                  AND result_json IS NOT NULL AND deleted=0 ORDER BY request_key
                """, String.class)).containsExactly("ZF3961", "ZF3962", "ZF3965");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order o JOIN finance_receivable r ON r.order_no=o.order_no
                WHERE o.id BETWEEN 3961 AND 3965 AND o.paid_at IS NULL AND o.status IN ('CLOSED','CANCELLED')
                  AND r.deleted=1 AND r.status='CLOSED' AND r.received_amount=0
                """, Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM trade_order_admin_request WHERE request_key IN ('DD3961','DD3962','DD3965')
                  AND action_code IN ('RELEASE_ORDER','CREATE_FULFILLMENT')
                """, Integer.class)).isZero();
    }

    private void assertHiddenReservation(String member, String no) throws Exception {
        assertThat(invoices.find(no)).isNull();
        get(member, "/" + no, 404);
        assertInvalidAllocation(member);
    }

    private void assertInvalidAllocation(String member) throws Exception {
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.ALLOCATION);
        assertThat(invoices.reserved(List.of("DD3923"), null)).singleElement().satisfies(held -> {
            assertThat(held.allocationValid()).isFalse();
            assertThat(held.amount()).isEqualByComparingTo("180.00");
        });
    }

    /** 用隔离库模拟票务回写。未提交、回滚、串申请、部分、超额或重复红票均不能释放原单。 */
    private void verifyReversal(String member, String no, String foreign) throws Exception {
        String insert = """
                INSERT INTO finance_invoice_document(id,request_no,doc_type,invoice_no,amount,red_for_invoice_no)
                VALUES (?,?,'RED',?,?,'FP3979')
                """;
        transactions.executeWithoutResult(tx -> {
            jdbc.update(insert, 3980, no, "FP3980", 180);
            // 写入方尚未提交时，独立 HTTP 请求仍只能看到有效蓝票。
            try {
                assertThat(canApply(member)).isFalse();
                assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.NO_BALANCE);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            tx.setRollbackOnly();
        });
        assertBlueReserved(member, no);
        jdbc.update(insert, 3980, foreign, "FP3980", 180);
        assertBlueReserved(member, no);
        for (String amount : List.of("0.01", "-179.99", "180.01", "0.00")) {
            jdbc.update("UPDATE finance_invoice_document SET request_no=?,amount=? WHERE id=3980", no, amount);
            assertBlueReserved(member, no);
        }
        jdbc.update("UPDATE finance_invoice_document SET amount=180 WHERE id=3980");
        // 同一内部票号重放由唯一键阻止；不同票号的重复红冲需要财务复核，不能按两次释放。
        assertThatThrownBy(() -> jdbc.update(insert, 3981, no, "FP3980", 180)).isInstanceOf(DuplicateKeyException.class);
        jdbc.update(insert, 3981, no, "FP3981", -180);
        assertBlueReserved(member, no);
        jdbc.update("UPDATE finance_invoice_document SET status='RED_REVERSED' WHERE invoice_no='FP3979'");
        assertHiddenReservation(member, no);
        jdbc.update("UPDATE finance_invoice_document SET deleted=1 WHERE id=3981");
        jdbc.update("UPDATE finance_invoice_document SET amount=0.01 WHERE id=3980");
        assertHiddenReservation(member, no);
        jdbc.update("UPDATE finance_invoice_document SET amount=180 WHERE id=3980");
        assertThat(invoices.find(no)).isNull();
        assertThat(invoices.reserved(List.of("DD3922", "DD3923"), null)).isEmpty();
        assertThat(canApply(member)).isTrue();
    }

    private void assertBlueReserved(String member, String no) throws Exception {
        assertThat(invoices.find(no).invoiceNo()).isEqualTo("FP3979");
        assertThat(get(member, "/" + no, 200).at("/invoice/status").asString()).isEqualTo("ISSUED");
        var reserved = invoices.reserved(List.of("DD3922", "DD3923"), null);
        assertThat(reserved).extracting(row -> row.orderNo()).containsExactly("DD3923");
        assertThat(reserved).allSatisfy(row -> assertThat(row.amount()).isEqualByComparingTo("180.00"));
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, List.of("DD3923"), 409)).isEqualTo(InvoiceBlockReason.NO_BALANCE);
    }

    /** 已撤销和已红冲的两笔订单各自重新申请，分别核对净额。 */
    private void verifyNetInvoice(String member) throws Exception {
        var order = List.of("DD3923");
        assertThat(canApply(member)).isTrue();
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,status)
                VALUES (3940,'TK3940','ZF3923','DD3923','WECHAT',60.01,'PENDING')
                """);
        for (var stage : List.of("PENDING", "PROCESSING", "FAILED", "SUCCEEDED")) {
            jdbc.update("UPDATE finance_refund_txn SET status=? WHERE id=3940", stage);
            assertThat(canApply(member)).as(stage).isFalse();
            // 成功时缺少渠道回执不能作为可扣减的退款。
            assertThat(apply(member, order, 409)).isEqualTo(
                    "PENDING".equals(stage) || "PROCESSING".equals(stage)
                            ? InvoiceBlockReason.REFUND_PENDING : InvoiceBlockReason.REFUND_FAILED);
        }
        jdbc.update("""
                UPDATE finance_refund_txn SET refunded_at=UTC_TIMESTAMP(6)-INTERVAL 20 SECOND,
                    channel_refund_no='WX-REFUND-3940',refund_amount=180 WHERE id=3940
                """);
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.FULL_REFUND);
        // 原支付串单或丢失时不得忽略退款并再次按全额开票。
        for (String source : List.of("ZF3922", "ZF3999")) {
            jdbc.update("UPDATE finance_refund_txn SET payment_txn_no=? WHERE id=3940", source);
            assertThat(canApply(member)).as(source).isFalse();
            assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.REFUND_FAILED);
        }
        jdbc.update("UPDATE finance_refund_txn SET payment_txn_no='ZF3923' WHERE id=3940");
        jdbc.update("UPDATE finance_payment_txn SET deleted=1 WHERE txn_no='ZF3923'");
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.REFUND_FAILED);
        jdbc.update("UPDATE finance_payment_txn SET deleted=0 WHERE txn_no='ZF3923'");
        jdbc.update("UPDATE finance_refund_txn SET refund_amount=60.01 WHERE id=3940");
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,status,
                    refunded_at,channel_refund_no)
                VALUES (3941,'TK3941','ZF3923','DD3923','WECHAT',120,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,'WX-REFUND-3941')
                """);
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.REFUND_FAILED);
        // 有效回执固定在实付之后、核对之前，另测未来回执及早于实付的异常时序。
        jdbc.update("UPDATE finance_refund_txn SET refund_amount=10.01,refunded_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY WHERE id=3941");
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.REFUND_FAILED);
        jdbc.update("""
                UPDATE finance_refund_txn SET refunded_at=(
                    SELECT paid_at FROM finance_payment_txn WHERE txn_no='ZF3923')-INTERVAL 1 MICROSECOND WHERE id=3941
                """);
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.REFUND_FAILED);
        jdbc.update("UPDATE finance_refund_txn SET refunded_at=UTC_TIMESTAMP(6)-INTERVAL 10 SECOND WHERE id=3941");
        assertThat(canApply(member)).isTrue();
        String reissued = apply(member, List.of("DD3922"));
        assertThat(get(member, "/" + reissued, 200).at("/invoice/totalAmount").asInt()).isEqualTo(180);
        String request = apply(member, order);
        assertThat(request).isNotEqualTo(reissued);
        var detail = get(member, "/" + request, 200);
        assertThat(detail.at("/invoice/totalAmount").asDouble()).isEqualTo(109.98);
        assertThat(detail.at("/orders/0/amount").asDouble()).isEqualTo(109.98);
        assertThat(canApply(member)).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.NO_BALANCE);
    }

    /** 账期只扣一次冲减额，已核销之后发生的线上退款只扣一次成功实退。 */
    private void verifyCreditInvoice(String member) throws Exception {
        jdbc.update("UPDATE trade_order SET credit_term_code='NET15',credit_term_days=15 WHERE id=3926");
        jdbc.update("""
                INSERT INTO contract_order_agreement(id,contract_no,order_no,club_code,template_code,template_version_no,
                    contract_amount,credit_days,due_date,status,signed_at,signer_user_no,sign_mode,signature_image,signed_pdf)
                SELECT 3942,'HT3926',o.order_no,o.club_code,'CT-15',1,o.payable_amount,o.credit_term_days,
                    DATE(o.created_at + INTERVAL 8 HOUR) + INTERVAL 15 DAY,'SIGNED',o.created_at - INTERVAL 1 SECOND,
                    o.user_no,'HANDWRITING',JSON_OBJECT('file_key','test/HT3926.png','url',''),
                    JSON_OBJECT('file_key','test/HT3926.pdf','url','') FROM trade_order o WHERE o.id=3926
                """);
        jdbc.update("""
                UPDATE finance_receivable SET adjusted_amount=180,status='CLOSED',due_date=(
                    SELECT due_date FROM contract_order_agreement WHERE id=3942) WHERE id=3926
                """);
        var order = List.of("DD3926");
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.CREDIT_ADJUSTED);
        jdbc.update("UPDATE finance_receivable SET adjusted_amount=20,status='PAID',received_amount=160 WHERE id=3926");
        jdbc.update("UPDATE finance_payment_txn SET amount=160 WHERE id=3926");
        jdbc.update("""
                INSERT INTO finance_receipt(id,receipt_no,club_code,pay_channel,bank_serial_no,amount,unallocated_amount,status,received_at)
                VALUES (3943,'SK3943','CL-INV','WECHAT','WX-MI3926',160,0,'CONFIRMED',UTC_TIMESTAMP(6)-INTERVAL 30 SECOND)
                """);
        jdbc.update("""
                INSERT INTO finance_receipt_allocation(id,receipt_no,receivable_no,allocated_amount,alloc_type)
                VALUES (3944,'SK3943','AR3926',160,'ALLOCATE')
                """);
        assertThat(canApply(member, "DD3926")).isTrue();
        jdbc.update("UPDATE finance_receipt SET club_code='CL-OTHER' WHERE id=3943");
        assertThat(canApply(member, "DD3926")).isFalse();
        assertThat(apply(member, order, 409)).isEqualTo(InvoiceBlockReason.CREDIT);
        jdbc.update("UPDATE finance_receipt SET club_code='CL-INV' WHERE id=3943");
        jdbc.update("UPDATE finance_payment_txn SET deleted=1 WHERE id=3926");
        assertThat(canApply(member, "DD3926")).isFalse();
        assertThat(apply(member, order, 409)).contains("账期收款流水");
        // 相同应收改为真实线下核销时，无线上支付单也应允许开票。
        jdbc.update("UPDATE finance_receipt SET pay_channel='BANK_TRANSFER' WHERE id=3943");
        assertThat(canApply(member, "DD3926")).isTrue();
        jdbc.update("UPDATE finance_receipt SET pay_channel='WECHAT' WHERE id=3943");
        jdbc.update("UPDATE finance_payment_txn SET deleted=0 WHERE id=3926");
        jdbc.update("""
                INSERT INTO finance_refund_txn(id,refund_no,payment_txn_no,order_no,channel,refund_amount,status,
                    refunded_at,channel_refund_no)
                VALUES (3945,'TK3945','ZF3926','DD3926','WECHAT',10,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 10 SECOND,'WX-REFUND-3945')
                """);
        jdbc.update("UPDATE finance_payment_txn SET price_version_no=2 WHERE id=3926");
        assertThat(apply(member, order, 409)).contains("账期收款流水");
        jdbc.update("UPDATE finance_payment_txn SET price_version_no=1 WHERE id=3926");
        var candidate = get(member, "/candidates", 200);
        // DD3924 先前已撤销申请，开票占用已释放，也必须重新出现在候选中。
        assertThat(candidate.path("total").asInt()).isEqualTo(2);
        assertThat(candidate.at("/items/1/orderNo").asString()).isEqualTo("DD3924");
        assertThat(candidate.at("/items/0/orderNo").asString()).isEqualTo("DD3926");
        assertThat(candidate.at("/items/0/availableAmount").asInt()).isEqualTo(150);
        String request = apply(member, order);
        assertThat(get(member, "/" + request, 200).at("/invoice/totalAmount").asInt()).isEqualTo(150);
    }

    private void assertGiftReceiptsRequired(String token) throws Exception {
        var first = get(token, "/candidates?size=2&page=1", 200);
        assertThat(first.path("total").asInt()).isEqualTo(2);
        assertThat(first.path("items").size()).isEqualTo(2);
        assertThat(first.toString()).doesNotContain("DD3922");
        assertThat(get(token, "/candidates?size=2&page=2", 200).path("items").size()).isZero();
        var detail = orderDetail(token, "DD3922");
        assertThat(detail.path("canApplyInvoice").asBoolean()).isFalse();
        assertThat(detail.path("availableInvoiceAmount").asDouble()).isZero();
        assertThat(detail.path("invoiceBlockReason").asString()).isEqualTo(InvoiceBlockReason.UNSIGNED);
        assertThat(apply(token, List.of("DD3922"), 409)).isEqualTo(InvoiceBlockReason.UNSIGNED);
        assertThat(invoices.reserved(List.of("DD3922"), null)).isEmpty();
        assertThat(get(token, "", 200).path("total").asInt()).isZero();
    }

    private boolean canApply(String token) throws Exception {
        return canApply(token, "DD3923");
    }

    private void checkListInvoice(String token, String no, String status, boolean enabled) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mini/v1/trade/orders?size=20"))
                .header("Authorization", "Bearer " + token).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        for (var row : json.readTree(response.body()).get("items")) {
            if (!no.equals(row.get("orderNo").asString())) continue;
            assertThat(row.get("invoiceStatus").asString()).isEqualTo(status);
            assertThat(row.get("canApplyInvoice").asBoolean()).isEqualTo(enabled);
            var detail = orderDetail(token, no);
            assertThat(detail.get("canApplyInvoice").asBoolean()).isEqualTo(enabled);
            assertThat(detail.at("/order/canApplyInvoice").asBoolean()).isEqualTo(enabled);
            return;
        }
        throw new AssertionError("订单列表未返回 " + no);
    }

    private JsonNode orderDetail(String token, String orderNo) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/mini/v1/trade/orders/" + orderNo))
                .header("Authorization", "Bearer " + token).GET().build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        return json.readTree(result.body());
    }

    private boolean canApply(String token, String orderNo) throws Exception {
        var detail = orderDetail(token, orderNo);
        boolean eligible = detail.get("canApplyInvoice").asBoolean();
        assertThat(detail.path("availableInvoiceAmount").asDouble() > 0).isEqualTo(eligible);
        assertThat(detail.path("invoiceBlockReason").isNull()).isEqualTo(eligible);
        return eligible;
    }

    private InvoiceSource source(String name) {
        return new InvoiceSource("FP3979", name + "-number", null, name + ".pdf",
                json.writeValueAsString(Map.of("file_key", "invoice/" + name + ".pdf", "url", "")), "new".equals(name) ? 3 : null);
    }

    private String apply(String token, List<String> orders) throws Exception {
        return apply(token, orders, 200);
    }

    private String apply(String token, List<String> orders, int expected) throws Exception {
        return apply(token, orders, expected, UUID.randomUUID().toString());
    }

    private String apply(String token, List<String> orders, int expected, String key) throws Exception {
        var body = Map.of("orderNos", orders, "title", "台球俱乐部", "invoiceType", "VAT_NORMAL",
                "receiveEmail", "finance@example.test");
        var request = HttpRequest.newBuilder(endpoint("")).header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json").header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(expected);
        var payload = json.readTree(result.body());
        if (expected == 200) return payload.get("requestNo").asString();
        if (expected == 409 && InvoiceBlockReason.UNSIGNED.equals(payload.path("detail").asString())) {
            assertThat(payload.path("reasonCode").asString()).isEqualTo("72000229");
        }
        if (expected == 400) {
            assertThat(payload.path("code").asString()).isEqualTo("INVALID_PARAMETER");
            switch (orders.size()) {
                case 0 -> assertOrderError(payload, "INVOICE_ORDER_REQUIRED", "72000032");
                case 1 -> assertOrderError(payload, "INVOICE_ORDERS_INVALID", "72000049");
                default -> assertOrderError(payload, "INVOICE_SINGLE_ORDER_REQUIRED", "72000267");
            }
            assertThat(payload.at("/errors/0/field").asString()).isEqualTo("orderNos");
        } else {
            assertThat(payload.path("code").asString()).isEqualTo("STATE_CONFLICT");
        }
        assertThat(payload.path("reasonCode").isString()).isTrue();
        assertThat(payload.path("reasonCode").asString()).matches("72[0-9]{6}");
        assertThat(payload.path("reason").asString()).matches("[A-Z][A-Z0-9_]+");
        assertThat(payload.path("status").asInt()).isEqualTo(expected);
        assertThat(payload.path("traceId").asString()).isNotBlank().isEqualTo(result.headers().firstValue("X-Trace-Id").orElseThrow());
        return payload.path("detail").asString();
    }

    private void assertOrderError(JsonNode payload, String reason, String number) {
        assertThat(payload.path("reason").asString()).isEqualTo(reason);
        assertThat(payload.path("reasonCode").asString()).isEqualTo(number);
    }

    private URI endpoint(String suffix) {
        return URI.create("http://127.0.0.1:" + port + BASE + suffix);
    }

    private HttpResponse<byte[]> read(String token, String suffix) throws Exception {
        var req = HttpRequest.newBuilder(endpoint(suffix)).timeout(Duration.ofSeconds(20));
        if (token != null) {
            req.header("Authorization", "Bearer " + token);
        }
        return http.send(req.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode get(String token, String suffix, int status) throws Exception {
        var response = read(token, suffix);
        assertThat(response.statusCode()).as(suffix).isEqualTo(status);
        var payload = json.readTree(response.body());
        if (status >= 400) {
            assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
            assertThat(payload.path("detail").asString()).isNotBlank();
            assertThat(payload.path("code").asString()).isNotBlank();
            assertThat(payload.path("traceId").asString()).isEqualTo(response.headers().firstValue("X-Trace-Id").orElseThrow());
        }
        return payload;
    }

    private String token(long userId) {
        byte[] opaque = new byte[32];
        new SecureRandom().nextBytes(opaque);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(opaque);
        tokens.opsForValue().set("rigour:mall:auth:mini:token:" + token, userId + "|1", Duration.ofMinutes(10));
        return token;
    }

    // 同一批夹具固定为同一创建时刻，明确覆盖 created_at 相同按 id 降序跨页的场景。
    private java.time.LocalDateTime batchCreatedAt;

    private void seedOrder(int id, String userNo) {
        if (batchCreatedAt == null) {
            batchCreatedAt = jdbc.queryForObject("SELECT UTC_TIMESTAMP(6) - INTERVAL 3 MINUTE", java.time.LocalDateTime.class);
        }
        String order = "DD" + id;
        jdbc.update("""
                INSERT INTO trade_order(id,order_no,order_type,pay_mode,user_no,club_code,goods_amount,discount_amount,
                    payable_amount,status,paid_at,pay_expire_at,current_price_version_no,freight_amount,created_at)
                VALUES (?,?,'CLUB','CASH',?,'CL-INV',180,0,180,?,UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE,UTC_TIMESTAMP(6)+INTERVAL 1 HOUR,1,0,
                    ?)
                """, id, order, userNo, id == 3922 ? "TO_SHIP" : "COMPLETED", batchCreatedAt);
        jdbc.update("""
                INSERT INTO trade_order_price_version(id,order_no,version_no,source_type,original_amount,discount_rate,adjusted_amount)
                VALUES (?,?,1,'SYSTEM_QUOTE',180,1,180)
                """, id, order);
        jdbc.update("""
                INSERT INTO finance_receivable(id,receivable_no,order_no,club_code,receivable_amount,received_amount,status)
                VALUES (?,?,?,'CL-INV',180,0,'OPEN')
                """, id, "AR" + id, order);
        jdbc.update("""
                INSERT INTO finance_payment_txn
                    (id,txn_no,order_no,channel,channel_txn_no,amount,status,paid_at,price_version_no)
                VALUES (?,?,?,'WECHAT',?,180,'SUCCEEDED',UTC_TIMESTAMP(6)-INTERVAL 2 MINUTE,1)
                """, id, "ZF" + id, order, "WX-MI" + id);
    }
}
