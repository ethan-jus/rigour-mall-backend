package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.supply.api.DispatchWarehouse;
import com.rigour.mall.supply.api.OrderSupplyReads;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 一次结算的有效仓库与分仓策略。按明细计算，不创建仓配任务或提前占用库存。
 * @param directCategories 总部直发品类编码，适用于其各级子品类
 * @param headquarters 由仓储候选顺序确定的首选总部仓编码，暂无可用仓时为空
 * @param regional 唯一启用的同城仓编码，无法确定时为空
 */
record CheckoutWarehouses(Set<String> directCategories, String headquarters, String regional) {
    private static final Logger LOG = LoggerFactory.getLogger(CheckoutWarehouses.class);

    static CheckoutWarehouses resolve(OrderSupplyReads supply, ObjectMapper json, String city,
                                      LocalDateTime now, boolean lock) {
        if (city == null || city.isBlank()) {
            throw BizException.stateConflict("收货地址缺少城市编码，请重新选择地址");
        }
        JsonNode array = null;
        try {
            String policy = supply.headquartersCategories(now, lock);
            if (policy != null) array = json.readTree(policy);
        } catch (RuntimeException ex) {
            routingFailure("直发策略", lock, ex);
        }
        List<DispatchWarehouse> candidates;
        try {
            candidates = supply.dispatchCandidates(city, lock);
        } catch (RuntimeException ex) {
            routingFailure("发货仓候选", lock, ex);
            candidates = List.of();
        }
        if (candidates == null || candidates.stream().anyMatch(w -> w == null
                || w.warehouseCode() == null || w.warehouseCode().isBlank())) {
            LOG.warn("仓库候选不完整，保留待分仓 traceId={} 提交复核={}", MDC.get("orderTraceId"), lock);
            candidates = List.of();
        }
        var hq = candidates.stream().filter(DispatchWarehouse::headquarters).toList();
        var local = candidates.stream().filter(w -> !w.headquarters()).toList();
        LOG.info("下单分仓候选 traceId={} 收货城市={} 提交复核={} 总部仓数={} 城市仓数={}",
                MDC.get("orderTraceId"), city, lock, hq.size(), local.size());
        String preferred = DispatchWarehouse.preferredHeadquarters(hq);
        if (hq.size() > 1 || local.size() > 1 || preferred == null) {
            LOG.warn("分仓候选异常 收货城市={} 城市仓数={} 总部仓数={} 首选总部仓={} 提交复核={}",
                    city, local.size(), hq.size(), preferred, lock);
        }
        // 同城无仓或多仓均由总部承接，不根据商品名称猜测直发品类。
        Set<String> categories = new HashSet<>();
        if (local.size() != 1) return new CheckoutWarehouses(categories, preferred, null);
        if (array == null || !array.isArray() || array.valueStream().anyMatch(
                code -> !code.isString() || code.asString().isBlank())) {
            LOG.warn("总部直发策略缺失或无效，本次统一走总部仓 收货城市={} 总部仓={}", city, preferred);
            return new CheckoutWarehouses(categories, preferred, null);
        }
        for (var code : array) categories.add(code.asString().trim());
        return new CheckoutWarehouses(categories, preferred, local.getFirst().warehouseCode());
    }

    private static void routingFailure(String source, boolean lock, RuntimeException failure) {
        // 仓储接口不可用可延后分仓。共用数据库的死锁、断连等可能已回滚下单事务，不能继续写单。
        if (failure instanceof DataAccessException || failure instanceof TransactionException) throw failure;
        LOG.warn("{}读取失败，按缺失处理 traceId={} 提交复核={} 异常类型={}",
                source, MDC.get("orderTraceId"), lock, failure.getClass().getSimpleName());
    }

    String code(String category, String parent, String root) {
        boolean direct = directCategories.contains(category) || directCategories.contains(parent)
                || directCategories.contains(root);
        return direct || regional == null ? headquarters : regional;
    }
}
