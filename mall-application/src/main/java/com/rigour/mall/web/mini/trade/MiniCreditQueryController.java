package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.foundation.PageResponse;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.MiniOrderContractQueries;
import com.rigour.mall.usecase.trade.checkout.MiniCreditOptionQueries;
import com.rigour.mall.usecase.trade.checkout.MiniCreditOptions;
import com.rigour.mall.usecase.trade.view.MiniContractPage;
import com.rigour.mall.usecase.trade.view.MiniCreditNotice;
import com.rigour.mall.usecase.trade.view.MiniOrderContract;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 只读小程序账期接口。查询不生成签名凭证、不修改订单、不操作授信。 */
@RestController
@RequestMapping("/api/mini/v1/trade")
@SecurityRequirement(name = "miniBearer")
@Tag(name = "小程序订单")
@ApiResponse(responseCode = "400", description = "俱乐部或订单编号无效、未选择下单俱乐部或合同筛选分页参数无效")
@ApiResponse(responseCode = "401", description = "小程序登录会话失效")
@ApiResponse(responseCode = "403", description = "当前会员无效或尚未核验下单手机号")
@ApiResponse(responseCode = "404", description = "俱乐部或本人合同不可见")
class MiniCreditQueryController {
    private static final Logger LOG = LoggerFactory.getLogger(MiniCreditQueryController.class);
    private final MiniCreditOptionQueries terms;
    private final MiniOrderContractQueries contracts;

    MiniCreditQueryController(MiniCreditOptionQueries terms, MiniOrderContractQueries contracts) {
        this.terms = terms;
        this.contracts = contracts;
    }

    @GetMapping("/order-credit-options")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "orderShopCreditOptions", summary = "查询可用账期档位（确认订单页）",
            description = "仅当店负责人和店长按授权查询。新单按合同金额建立应收，不设额度。保留本店停用限制。签约还须核对 signingReady，仅返回已绑定生效合同的档位。cashEnabled 表示现金支付开关，items 仅列可选的生效账期。切换后须重新报价。")
    MiniCreditOptions options(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                              @Parameter(description = "唯一俱乐部时可省略，多俱乐部必须指定。")
                              @RequestParam(required = false) String clubId,
                              HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        var selected = TradeRequestIds.club(clubId);
        LOG.info("小程序查询账期档位 会员={} 指定俱乐部={}", buyer.userId(), selected);
        var view = terms.options(buyer.userId(), selected);
        OrderRequestLogFilter.result(request, Map.of("档位数", view.items().size(), "俱乐部采购", view.clubId() != null));
        return view;
    }

    @GetMapping(value = "/order-contracts", produces = "application/json")
    @ApiResponse(responseCode = "200", description = "本人合同清单和各状态数量", useReturnTypeSchema = true)
    @Operation(operationId = "orderShopContracts", summary = "查询本人订单合同列表",
            description = "按原下单会员及签署人授权。仅查询历史待签，已结清优先于到期，超过北京时间到期日且仍欠款才属于已到期。"
                    + "全部页签另含待核实记录。详情按订单编号单独读取。")
    MiniContractPage page(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                          @Parameter(description = "合同页签，默认 ALL。")
                          @RequestParam(defaultValue = "ALL") MiniContractPage.Filter status,
                          @RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "20") int size,
                          HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        var result = contracts.page(buyer.userId(), status, page, size);
        OrderRequestLogFilter.result(request, Map.of("合同筛选", status.name(), "页码", page, "总份数", result.total()));
        return result;
    }

    @GetMapping("/credit-reminders")
    @ApiResponse(responseCode = "200", description = "本人小程序站内还款提醒记录，按实际发送时间倒序", useReturnTypeSchema = true)
    @Operation(operationId = "orderShopCreditReminders", summary = "查询本人账期还款提醒记录",
            description = "账期概览可跨本人订单查询，订单详情传订单号。仅查本人实际生成的站内记录。以到期日为准，提前 N 天和当日各一次，逾期每 N 天一次。N 取后台当前配置，0 不提醒。无记录或非本人返回空页。查询不发消息。")
    PageResponse<MiniCreditNotice> notices(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
            @Parameter(description = "可选的本人账期订单号。") @RequestParam(required = false) String orderNo,
            @Parameter(description = "页码，从 1 开始。") @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "每页 1 至 100 条。") @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        if (orderNo != null && !orderNo.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")) {
            throw TradeError.ORDER_NUMBER_INVALID.field("orderNo");
        }
        var result = contracts.notices(buyer.userId(), orderNo, page, size);
        OrderRequestLogFilter.result(request, Map.of("页码", page, "提醒记录数", result.total()));
        return result;
    }

    @GetMapping("/orders/{orderNo}/contract")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "orderShopContract", summary = "查询本人订单合同详情",
            description = "按下单冻结的版本和日期读取合同全文及可用分区，历史合同无分区时展示全文。仅返回本人签署的原件，每次重新签发临时地址。仅限本人待签预览或已签合同。")
    @ApiResponse(responseCode = "409", description = "订单和合同的成交金额或天数不一致")
    MiniOrderContract contract(@Parameter(hidden = true) @AuthenticationPrincipal MiniBuyerPrincipal buyer,
                               @PathVariable String orderNo,
                               @Parameter(description = "仅本人展开已签手写签名时传 true，默认不签发独立手签链接。")
                               @RequestParam(defaultValue = "false") boolean includeSignature,
                               HttpServletRequest request, HttpServletResponse response) {
        if (!orderNo.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,31}")) {
            throw TradeError.ORDER_NUMBER_INVALID.field("orderNo");
        }
        response.setHeader("Cache-Control", "private, no-store");
        LOG.info("小程序查询订单合同 会员={} 订单={}", buyer.userId(), orderNo);
        var view = contracts.contract(buyer.userId(), orderNo, includeSignature);
        // 留档和本次签发是两件事。只记录形态，禁止记录私桶地址、对象键或参数值。
        var file = view.contractFile();
        String url = file == null ? null : file.url();
        boolean present = url != null && !url.isBlank();
        OrderRequestLogFilter.result(request, Map.of("合同状态", view.status(), "模板版本", view.versionNo(),
                "有签后原件", file != null, "原件地址长度", present ? url.length() : 0,
                "原件地址含查询参数", present && url.indexOf('?') > 0 && url.indexOf('?') < url.length() - 1,
                "缺失变量数", view.unresolvedVariables().size()));
        return view;
    }
}
