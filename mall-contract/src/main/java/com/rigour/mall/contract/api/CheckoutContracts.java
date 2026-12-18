package com.rigour.mall.contract.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 供下单用例核验当前合同模板并冻结订单合同。 */
public interface CheckoutContracts {
    /** 按已启用档位绑定的模板编码批量返回各自当前生效的最新版本，未生效编码不返回。 */
    List<ContractTemplate> activeTemplates(List<String> codes);

    /** 仅查询本次预结算已核验的生效版本，不提供草稿或历史版本。 */
    TemplateText preview(ContractTemplate template);

    /** 标题和纯文本用于展示，私桶电子章键仅供服务端签后归档，不向下单人单独提供。 */
    record TemplateText(String title, String content, String sealFileKey) {}

    /** 仅查已核验且当前有效的本人签约授权。提交时在订单事务中锁定，不以会员昵称或俱乐部简称补齐。 */
    SigningAuthority authority(String clubCode, String userNo, boolean lock);

    /** 签约双方主体全称和登记编号、实际签署人姓名、可追溯的授权凭证编号。 */
    record SigningAuthority(String buyerName, String buyerCode, String sellerName, String sellerCode,
                            String signerName, String authorizationNo) {}

    /** 仅用于本人订单。按订单与俱乐部核对冻结合同，已签时须签署人也是该会员，不可见时返回空。 */
    OrderContractView forBuyer(String orderNo, String clubCode, String userNo);

    /**
     * 读取模板编码下当前生效的最新版本。
     *
     * @param templateCode 账期档位配置的模板业务编码。
     * @param lock 下单时在外层事务内持共享锁，普通预结算为 false。
     * @return 仍可使用的模板版本，未配置或未生效时为空。
     */
    ContractTemplate active(String templateCode, boolean lock);

    /**
     * 在创建订单的同一事务内冻结一份待签约合同。
     *
     * @param template 下单复核锁定的模板编码、业务版本和内部主键。
     * @param orderNo 对应销售订单业务编号。
     * @param contractNo 应用分配的唯一合同业务编号。
     * @param clubCode 采购俱乐部业务编号。
     * @param amount 本单应付合同金额，人民币元。
     * @param days 采用的自然日账期天数。
     * @param dueDate 从下单日起按商城业务日历确定的到期日期。
     */
    void createPending(ContractTemplate template, String orderNo, String contractNo,
                       String clubCode, BigDecimal amount, int days, LocalDate dueDate);

    /** 在建单事务内按锁定的生效版本写入已签合同与签后文件引用，不修改任何历史合同。 */
    void createSigned(ContractTemplate template, String orderNo, String contractNo, String clubCode,
                      BigDecimal amount, int days, LocalDate dueDate, SignedCheckoutAgreement evidence);

    /** 锁定下单时的本人合同及签署依据，供签约放行事务核验。 */
    OrderContractView lockForRelease(String orderNo, String clubCode, String userNo);

    /** 批查已签约订单和签约回执编号，放行时仍需重新加锁复核。 */
    List<SignedOrder> signedOrders(List<String> orderNos);

    /** 销售订单号及该单的电子合同编号。 */
    record SignedOrder(String orderNo, String contractNo) {}
}
