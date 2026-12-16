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
import tools.jackson.databind.ObjectMapper;

/**
 * 一次结算的有效仓库与分仓策略。按明细计算，不创建仓配任务或提前占用库存。
 * @param directCategories 总部直发品类编码，适用于其各级子品类
 * @param headquarters 启用的总部仓候选
 * @param regional 与收货地址市编码一致的启用城市仓候选
 */
record CheckoutWarehouses(Set<String> directCategories, List<DispatchWarehouse> headquarters,
                          List<DispatchWarehouse> regional) {
    private static final Logger LOG = LoggerFactory.getLogger(CheckoutWarehouses.class);

    static CheckoutWarehouses resolve(OrderSupplyReads supply, ObjectMapper json, String city,
                                      LocalDateTime now, boolean lock) {
        if (city == null || city.isBlank()) {
            throw BizException.stateConflict("收货地址缺少城市编码，请重新选择地址");
        }
        String policy = supply.headquartersCategories(now, lock);
        var candidates = supply.dispatchCandidates(city, lock);
        var hq = candidates.stream().filter(DispatchWarehouse::headquarters).toList();
        var local = candidates.stream().filter(w -> !w.headquarters()).toList();
        LOG.info("下单分仓候选 traceId={} 收货城市={} 提交复核={} 总部仓数={} 城市仓数={}",
                MDC.get("orderTraceId"), city, lock, hq.size(), local.size());
        // 全市无仓时所有商品均从总部出库。存在城市仓时须能判断哪些品类必须总部直发。
        Set<String> categories = new HashSet<>();
        if (policy != null) {
            var array = json.readTree(policy);
            if (!array.isArray()) {
                throw BizException.stateConflict("总部直发品类配置格式错误，请联系运营");
            }
            for (var code : array) {
                if (!code.isString() || code.asString().isBlank()) {
                    throw BizException.stateConflict("总部直发品类编码无效，请联系运营");
                }
                categories.add(code.asString().trim());
            }
        } else if (!local.isEmpty()) {
            throw BizException.stateConflict("缺少有效的总部直发品类配置，请联系运营");
        }
        return new CheckoutWarehouses(categories, hq, local);
    }

    String code(String category, String parent, String root) {
        boolean direct = directCategories.contains(category) || directCategories.contains(parent)
                || directCategories.contains(root);
        if (!direct && !regional.isEmpty()) {
            if (regional.size() != 1) {
                throw BizException.stateConflict("收货城市匹配到多个启用的城市仓，请联系运营核对");
            }
            return regional.getFirst().warehouseCode();
        }
        if (headquarters.size() != 1) {
            throw BizException.stateConflict(headquarters.isEmpty() ? "无可用的总部仓，请联系运营配置"
                    : "匹配到多个启用的总部仓，请联系运营核对");
        }
        return headquarters.getFirst().warehouseCode();
    }
}
