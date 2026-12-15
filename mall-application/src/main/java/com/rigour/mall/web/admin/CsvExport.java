package com.rigour.mall.web.admin;

import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.stream.Collectors;

public final class CsvExport {
    private final PrintWriter out;

    public CsvExport(HttpServletResponse response, String filename, String... header) throws IOException {
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=" + filename);
        out = response.getWriter();
        out.print("\uFEFF");
        row(header);
    }

    public void row(String... fields) {
        out.println(Arrays.stream(fields).map(CsvExport::cell).collect(Collectors.joining(",")));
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
