package com.rigour.mall.usecase.trade;

import com.rigour.mall.contract.api.TemplateManagement;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.identity.api.StaffPlatform.Scope;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.trade.api.TradeOrderReads;
import com.rigour.mall.usecase.trade.checkout.SignedContractArchive;
import com.rigour.mall.usecase.trade.view.ContractSections;
import com.rigour.mall.usecase.trade.view.OrderContractDetail;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 按订单的授权范围解析关联单据，杜绝以模板编码代替订单查历史合同。 */
@Service
public class ManageOrderSettings {
    private final TradeOrderReads trade;
    private final TemplateManagement contracts;
    private final OrderContractFiles files;

    private final SignedContractArchive archive;

    ManageOrderSettings(TradeOrderReads trade, TemplateManagement contracts, OrderContractFiles files,
                        SignedContractArchive archive) {
        this.archive = archive;
        this.trade = trade;
        this.contracts = contracts;
        this.files = files;
    }

    /** 订单全局权限和操作权限必须同时成立，未配置数据范围时拒绝访问。 */
    public static long require(Actor actor, String permission) {
        if (actor.access().permissions().get("orders") != Scope.ALL
                || actor.access().permissions().get(permission) != Scope.ALL) {
            throw TradeError.ORDER_OPERATION_FORBIDDEN.exception();
        }
        return actor.access().id();
    }

    /** 仅定位当前参考模板，不携带历史合同正文、签署凭据或文件地址。 */
    public record OrderTemplateReference(
            @Schema(description = "账期订单编号") String orderNo,
            @Schema(description = "下单时关联的模板编码，仅用于查看当前模板参考") String templateCode) {}

    @Transactional(readOnly = true)
    public OrderTemplateReference templateReference(Actor actor, String orderNo) {
        require(actor, "orders.contractTemplates");
        ManageOrderOperations.requireOrderNumber(orderNo);
        var order = trade.find(orderNo);
        if (order == null || order.settlementMode() != OrderSettlementMode.CREDIT) {
            throw TradeError.CONTRACT_INVISIBLE.exception();
        }
        return new OrderTemplateReference(order.orderNo(), contracts.referenceTemplateCode(order.orderNo()));
    }

    /** 通过已授权订单查合同快照，尚未生成合同或订单不存在时返回 404。 */
    @Transactional(readOnly = true)
    public OrderContractDetail contract(Actor actor, String orderNo) {
        require(actor, "orders");
        ManageOrderOperations.requireOrderNumber(orderNo);
        var order = trade.find(orderNo);
        if (order == null) {
            throw TradeError.ORDER_NOT_FOUND.exception();
        }
        var row = contracts.agreement(order.orderNo());
        var content = AgreementContent.render(trade, order, row);
        boolean hasSignature = "SIGNED".equals(row.status()) && row.signedAt() != null
                && archive.hasSignature(order.id(), row.contractNo(), row.signatureFileKey(), row.signatureDigest());
        String sealKey = actor.access().permissions().get("orders.contractTemplates") == Scope.ALL
                ? row.sealFileKey() : null;
        String sealUrl = files.sealUrl(sealKey);
        return new OrderContractDetail(row.orderNo(), row.contractNo(), row.templateCode(), row.versionNo(),
                row.title(), content.text(), ContractSections.from(row), content.missing(), row.status(), row.creditDays(), row.dueDate(), row.amount(),
                order.createdAt().toInstant(ZoneOffset.UTC), row.signedAt(),
                files.signedContract(row.status(), row.signedPdfKey()),
                sealUrl, sealKey != null && !sealKey.isBlank() && sealUrl == null,
                row.partyAName(), row.partyBName(), row.signerName(), hasSignature,
                hasSignature ? files.signedUrl(row.signatureFileKey()) : null);
    }
}
