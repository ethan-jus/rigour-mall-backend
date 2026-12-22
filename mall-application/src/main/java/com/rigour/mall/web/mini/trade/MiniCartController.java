package com.rigour.mall.web.mini.trade;

import com.rigour.mall.config.MiniBuyerPrincipal;
import com.rigour.mall.config.OrderRequestLogFilter;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.checkout.CartView;
import com.rigour.mall.usecase.trade.checkout.MiniCart;
import com.rigour.mall.usecase.trade.checkout.PurchaseLine;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 购物车只读取登录会员，采购俱乐部沿用订单确认页的选择规则。 */
@RestController
@RequestMapping("/api/mini/v1/trade/cart")
@Tag(name = "小程序购物车", description = "可选 clubId。默认选唯一可采购俱乐部，有多个必须指定，无可采购俱乐部时使用个人购物车。")
@SecurityRequirement(name = "miniBearer")
@ApiResponse(responseCode = "400", description = "购买数量、采购主体、版本或其他输入无效",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "401", description = "需要有效的小程序会员会话",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "403", description = "未完成下单手机号核验",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "404", description = "俱乐部或购物车明细不存在或无权访问",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "409", description = "货架、起订量、版本或加购防重键冲突",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
class MiniCartController {
    private static final Logger LOG = LoggerFactory.getLogger(MiniCartController.class);
    private final MiniCart cart;

    MiniCartController(MiniCart cart) {
        this.cart = cart;
    }

    @GetMapping
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "shopCart", summary = "购物车明细查询", description = "按当前目录估算已选商品金额，最终按地址及付款方式预结算。")
    CartView get(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @RequestParam(required = false) String clubId,
                 HttpServletRequest request) {
        return response(request, cart.get(buyer.userId(), subject(buyer, clubId, 0)));
    }

    @PostMapping("/items")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "shopCartAdd", summary = "购物车商品新增",
            description = "同规格累加并勾选。每次独立加购提供新的 Idempotency-Key，10 分钟内重放返回 409，请刷新购物车。")
    CartView add(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @RequestParam(required = false) String clubId,
                 @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody CheckoutItemRequest item,
                 HttpServletRequest request) {
        var line = new PurchaseLine(item.offerId(), item.skuCode(), item.quantity());
        return response(request, cart.add(buyer.userId(), subject(buyer, clubId, 1), line, key));
    }

    @PatchMapping("/items")
    @ApiResponse(responseCode = "200", description = "请求成功", useReturnTypeSchema = true)
    @Operation(operationId = "shopCartUpdate", summary = "购物车数量与选中状态变更",
            description = "传入行版本及绝对数量或勾选状态，最多 100 行。任一行失败时整体不变。")
    CartView update(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @RequestParam(required = false) String clubId,
                    @Valid @RequestBody CartChanges body, HttpServletRequest request) {
        var edits = new ArrayList<MiniCart.Edit>(body.items().size());
        for (int i = 0; i < body.items().size(); i++) {
            var item = body.items().get(i);
            String path = "items[" + i + "].";
            edits.add(new MiniCart.Edit(
                    TradeRequestIds.positive(item.itemId(), path + "itemId", TradeError.CART_ITEM_ID_INVALID),
                    TradeRequestIds.positive(item.version(), path + "version", TradeError.CART_ITEM_VERSION_INVALID),
                    item.quantity(), item.selected()));
        }
        return response(request, cart.change(buyer.userId(), subject(buyer, clubId, edits.size()), edits));
    }

    @DeleteMapping("/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "shopCartRemove", summary = "购物车商品移除")
    void remove(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @RequestParam(required = false) String clubId,
                @PathVariable String itemId, @RequestParam String version, HttpServletRequest request) {
        cart.remove(buyer.userId(), subject(buyer, clubId, 1),
                TradeRequestIds.positive(itemId, "itemId", TradeError.CART_ITEM_ID_INVALID),
                TradeRequestIds.positive(version, "version", TradeError.CART_ITEM_VERSION_INVALID));
        OrderRequestLogFilter.result(request, Map.of("移除行ID", itemId));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(operationId = "shopCartClear", summary = "购物车清空",
            description = "必须传回用户确认的整车版本。缺失或格式错误返回 400，版本变化返回 409。均不清空，请刷新并重新确认。")
    void clear(@AuthenticationPrincipal MiniBuyerPrincipal buyer, @RequestParam(required = false) String clubId,
               @Parameter(required = true, description = "购物车返回的整车版本，64 位小写十六进制。", schema = @Schema(pattern = "^[0-9a-f]{64}$"))
               @RequestParam(required = false) String cartRevision, HttpServletRequest request) {
        // 缺参交给业务层统一返回购物车字段错误，避免框架给出通用缺参提示。
        int removed = cart.clear(buyer.userId(), subject(buyer, clubId, 0), cartRevision);
        OrderRequestLogFilter.result(request, Map.of("移除行数", removed));
    }

    private static CartView response(HttpServletRequest request, CartView view) {
        OrderRequestLogFilter.result(request, Map.of("明细数", view.items().size(), "已选数量", view.selectedQuantity(),
                "折前金额", view.goodsAmount(), "预估现金应付", view.payableAmount()));
        return view;
    }

    private static Long subject(MiniBuyerPrincipal buyer, String clubId, int size) {
        Long requested = TradeRequestIds.club(clubId);
        LOG.info("购物车入参 traceId={} 会员ID={} 请求俱乐部ID={} 变更行数={}", MDC.get("orderTraceId"),
                buyer.userId(), requested, size);
        return requested;
    }
}
