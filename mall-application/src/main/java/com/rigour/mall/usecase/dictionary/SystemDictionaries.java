package com.rigour.mall.usecase.dictionary;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 后台字典查询。一次读取全部分组，不跨请求缓存，避免停用字典后仍参与展示。 */
@Service
public class SystemDictionaries {
    public static final List<String> ORDER_CODES = List.of("trade_order_status", "trade_order_pay_mode",
            "trade_order_payment_status", "trade_order_item_status");

    private final SystemDictMapper mapper;

    SystemDictionaries(SystemDictMapper mapper) {
        this.mapper = mapper;
    }

    /** 调用方先校验菜单权限。按请求顺序返回，停用、删除或不存在的分组返回空列表。 */
    public Map<String, List<DictOption>> options(List<String> codes) {
        return options(codes, false);
    }

    public Map<String, List<DictOption>> options(List<String> codes, boolean history) {
        Map<String, List<DictOption>> grouped = new LinkedHashMap<>();
        for (String code : codes) {
            grouped.put(code, new ArrayList<>());
        }
        for (var row : mapper.selectItems(codes, history)) {
            // MySQL 默认排序规则不区分大小写和重音。只返回精确请求并通过权限校验的分组。
            var group = grouped.get(row.dictCode());
            if (group != null) {
                group.add(new DictOption(row.itemCode(), row.itemLabel(), row.sortOrder(), row.enabled(), row.days()));
            }
        }
        return grouped;
    }

    /** 订单导出鉴权后调用一次，按类型编码、业务编码查展示名称。停用项不参与映射。 */
    public Map<String, Map<String, String>> orderLabels() {
        Map<String, Map<String, String>> labels = new LinkedHashMap<>();
        options(ORDER_CODES).forEach((type, options) -> {
            Map<String, String> names = new LinkedHashMap<>();
            for (var option : options) {
                names.put(option.code(), option.label());
            }
            labels.put(type, names);
        });
        return labels;
    }
}
