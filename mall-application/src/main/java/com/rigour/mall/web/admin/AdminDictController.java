package com.rigour.mall.web.admin;

import com.rigour.mall.foundation.BizException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统公共数据字典查询接口（驱动后台全部业务下拉选项，禁止页面硬编码魔法值）。
 */
@Tag(name = "系统字典", description = "按字典编码批量获取启用状态的数据字典项")
@RestController
@RequestMapping("/api/admin/v1/system/dicts")
@PreAuthorize("isAuthenticated()")
public class AdminDictController {
    public record DictOption(String code, String label, int sortOrder) {}

    private final SystemDictMapper mapper;

    public AdminDictController(SystemDictMapper mapper) {
        this.mapper = mapper;
    }

    @Operation(summary = "按字典编码批量查询启用字典项")
    @GetMapping
    public Map<String, List<DictOption>> listByCodes(@RequestParam String codes) {
        List<String> requested = List.of(codes.split(",")).stream()
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
        if (requested.isEmpty() || requested.size() > 30) {
            throw BizException.badRequest("请提供 1 至 30 个有效的字典编码");
        }
        Map<String, List<DictOption>> grouped = new LinkedHashMap<>();
        for (String code : requested) {
            grouped.put(code, new ArrayList<>());
        }
        for (var row : mapper.selectActiveItemsByCodes(requested)) {
            grouped.computeIfAbsent(row.dictCode(), k -> new ArrayList<>())
                    .add(new DictOption(row.itemCode(), row.itemLabel(), row.sortOrder()));
        }
        return grouped;
    }
}
