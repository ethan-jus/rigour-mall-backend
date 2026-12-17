package com.rigour.mall.web.admin;

import com.rigour.mall.foundation.tabular.ExportColumns;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public final class CsvExport {
    private final PrintWriter out;

    public CsvExport(HttpServletResponse response, String filename, String... header) throws IOException {
        this(responseWriter(response, filename), header);
    }

    private static PrintWriter responseWriter(HttpServletResponse response, String filename) throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);
        return response.getWriter();
    }

    public CsvExport(PrintWriter writer, String... header) {
        out = writer;
        out.print("\uFEFF");
        row(header);
    }

    public void row(String... fields) {
        out.println(Arrays.stream(fields).map(CsvExport::cell).collect(Collectors.joining(",")));
    }

    /** 仅允许整数类型直接输出负号。文本即使形似数字也沿用原有公式防护。 */
    public void rowWithIntegers(Object... fields) {
        out.println(Arrays.stream(fields)
                .map(field -> field instanceof Integer number
                        ? "\"" + number + "\"" : cell(Objects.toString(field, null)))
                .collect(Collectors.joining(",")));
    }

    /** 适用于有严格行数上限的小文件，保留 UTF-8 BOM 和提交前组装响应的行为。 */
    public static <T> byte[] encode(ExportColumns<T> columns, List<T> rows) {
        var csv = new StringBuilder("\uFEFF").append(Arrays.stream(columns.headers())
                .map(title -> title.matches("[\\p{L}\\p{N}（）]+") ? title : cell(title))
                .collect(Collectors.joining(","))).append('\n');
        for (T row : rows) {
            csv.append(Arrays.stream(columns.values(row)).map(CsvExport::cell)
                    .collect(Collectors.joining(","))).append('\n');
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static String time(LocalDateTime utc) {
        return utc == null
                ? ""
                : utc.atOffset(ZoneOffset.UTC)
                        .withOffsetSameInstant(ZoneOffset.ofHours(8))
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static String cell(String value) {
        if (value == null) return "\"\"";
        String stripped = value.stripLeading();
        if (!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0) value = "'" + value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
