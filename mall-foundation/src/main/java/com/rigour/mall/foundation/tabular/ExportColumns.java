package com.rigour.mall.foundation.tabular;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.PageResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;

/** 每列绑定标题与取值函数。只写显式列出的字段，不反射遍历业务对象。 */
public record ExportColumns<T>(List<Column<T>> columns) {
    public record Column<T>(String title, Function<T, ?> value) {}

    public ExportColumns {
        columns = List.copyOf(columns);
        if (columns.isEmpty() || columns.stream().anyMatch(c -> c.title() == null || c.title().isBlank())
                || columns.stream().map(Column::title).distinct().count() != columns.size()) {
            throw new IllegalArgumentException("导出列不能为空或重名");
        }
    }

    public static <T> Column<T> column(String title, Function<T, ?> value) {
        return new Column<>(title, value);
    }

    public String[] headers() {
        return columns.stream().map(Column::title).toArray(String[]::new);
    }

    public String[] values(T item) {
        return columns.stream().map(column -> column.value().apply(item))
                .map(value -> value instanceof BigDecimal amount ? amount.toPlainString() : Objects.toString(value, ""))
                .toArray(String[]::new);
    }

    /** 查询须有稳定排序。发现数量变化或中途缺页时放弃文件，禁止静默截断。 */
    public long writePages(IntFunction<PageResponse<T>> load, int limit, Consumer<String[]> write) {
        long count = 0;
        long total = -1;
        for (int page = 1; ; page++) {
            var result = load.apply(page);
            if (result.total() > limit) {
                throw BizException.badRequest("导出超过 " + limit + " 条，请缩小筛选范围");
            }
            if (page == 1) {
                total = result.total();
            }
            if (result.total() != total || count + result.items().size() > total
                    || (result.items().isEmpty() && count < total)) {
                throw BizException.stateConflict("导出期间数据已变化，请重新查询后再导出");
            }
            for (T item : result.items()) {
                write.accept(values(item));
            }
            count += result.items().size();
            if (count == total) {
                return count;
            }
        }
    }
}
