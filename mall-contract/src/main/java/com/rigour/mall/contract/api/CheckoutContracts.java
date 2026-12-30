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

    /** 独立核验资料的兼容读取。商城订单以本次报价的负责人验证码和本人手签为准。 */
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

    /** 仅新建账期订单使用。全部字段来自本次锁定复核的报价，金额为人民币元。 */
    record NewOrder(String orderNo, String contractNo, String clubCode, String userNo, ContractTemplate template,
                    BigDecimal amount, int days, LocalDate dueDate, String quoteHash) {}

    /**
     * 在建单事务中按订单、签署人、模板、金额、期限及报价摘要锁定已签回执。
     * 不匹配、未签或没有签署快照时返回空，不允许使用历史模板回退逻辑。
     */
    SignedCheckoutAgreement lockForCreation(NewOrder order);

    /** 当前报价的商城交易身份。仅使用俱乐部业务编码，不生成登记号或长期授权。 */
    record OrderParties(String buyerName, String buyerCode, String signerName) {
        public static final String HEADER = "签约信息\n";

        public String description(ContractTemplate template) {
            return "甲方 " + buyerName + "（俱乐部编码 " + buyerCode + "）\n乙方 " + template.sellerName()
                    + "\n甲方签署人 " + signerName + "  授权方式 本单负责人短信验证\n";
        }

        @Override
        public String toString() {
            return "OrderParties[已隐藏签署资料]";
        }
    }

    /** 从本单完整签署文本起点计算的 Java 字符串下标，不接受客户端传入。 */
    record SectionOffsets(int termsStart, int detailsStart) {}

    /** 仅本次负责人核验通过后，在建单事务内按锁定的版本写入已签合同与签后文件引用。 */
    void createSigned(ContractTemplate template, String orderNo, String contractNo, String clubCode,
                      BigDecimal amount, int days, LocalDate dueDate, OrderParties parties,
                      SectionOffsets offsets, SignedCheckoutAgreement evidence);

    /** 锁定下单时的本人合同及签署依据，供签约放行事务核验。 */
    OrderContractView lockForRelease(String orderNo, String clubCode, String userNo);

    /** 批查已签约订单和签约回执编号，放行时仍需重新加锁复核。 */
    List<SignedOrder> signedOrders(List<String> orderNos);

    /** 销售订单号及该单的电子合同编号。 */
    record SignedOrder(String orderNo, String contractNo) {}
}
