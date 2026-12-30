package com.rigour.mall.usecase.trade.view;

import com.rigour.mall.contract.api.CheckoutContracts.OrderParties;
import com.rigour.mall.contract.api.CheckoutContracts.SectionOffsets;
import com.rigour.mall.contract.api.OrderContractView;
import io.swagger.v3.oas.annotations.media.Schema;

/** 三个区域均为签署原文的一部分。模板允许出现同名标题，不能按关键词拆正文。 */
public record ContractSections(
        @Schema(description = "签约双方、签署人、授权方式、合同与订单编号、账期和到期日。") String signingInfo,
        @Schema(description = "仅本版模板展开后的条款，保留原有换行。") String terms,
        @Schema(description = "本单商品、赠品、各项费用和应付金额。") String transactionDetails) {

    private static final String TERMS = "\n\n合同条款\n";
    private static final String DETAILS = "\n\n本单成交明细\n";

    public String fullText() {
        return OrderParties.HEADER + signingInfo + TERMS + terms + DETAILS + transactionDetails;
    }

    public SectionOffsets offsets() {
        int start = OrderParties.HEADER.length() + signingInfo.length() + TERMS.length();
        return new SectionOffsets(start, start + terms.length() + DETAILS.length());
    }

    /** 仅按本次签约快照的边界读取。旧单、边界不完整或格式不符时由客户端直接展示全文。 */
    public static ContractSections from(OrderContractView row) {
        String text = row.content();
        Integer terms = row.termsStart();
        Integer details = row.detailsStart();
        if (!row.signedSnapshot() || text == null || terms == null || details == null
                || terms <= OrderParties.HEADER.length() + TERMS.length()
                || details <= terms || details >= text.length() || details - terms <= DETAILS.length()
                || !text.startsWith(OrderParties.HEADER) || !text.startsWith(TERMS, terms - TERMS.length())
                || !text.startsWith(DETAILS, details - DETAILS.length())) {
            return null;
        }
        return new ContractSections(text.substring(OrderParties.HEADER.length(), terms - TERMS.length()),
                text.substring(terms, details - DETAILS.length()), text.substring(details));
    }
}
