package com.rigour.mall.foundation.tabular;

import com.rigour.mall.foundation.BizException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 模板、表头校验与行映射共用列定义，沿用主档模板的星号必填约定。 */
public record ImportColumns(List<String> headers) {
    public ImportColumns {
        headers = List.copyOf(headers);
        if (headers.isEmpty() || headers.stream().map(ImportColumns::name).distinct().count() != headers.size()
                || headers.stream().anyMatch(title -> name(title).isBlank())) {
            throw new IllegalArgumentException("导入列不能为空或重名");
        }
    }

    private static String name(String header) {
        return header.endsWith("*") ? header.substring(0, header.length() - 1) : header;
    }

    public record Row(int number, Map<String, String> fields) {
        public String get(String field) {
            if (!fields.containsKey(field)) {
                throw new IllegalArgumentException("未声明的导入字段 " + field);
            }
            return fields.get(field);
        }
    }

    /** 输入已按模板对齐，缺失单元格传空串。行号为工作表中从 1 开始的原始行号。 */
    public Row bind(int number, List<String> values) {
        if (values.size() != headers.size()) {
            throw BizException.badRequest("第 " + number + " 行列数与模板不一致");
        }
        var fields = new HashMap<String, String>();
        for (int i = 0; i < headers.size(); i++) {
            String title = headers.get(i);
            String value = values.get(i).strip();
            if (title.endsWith("*") && value.isEmpty()) {
                throw BizException.badRequest("第 " + number + " 行，" + name(title) + "不能为空");
            }
            fields.put(name(title), value);
        }
        return new Row(number, Map.copyOf(fields));
    }
}
