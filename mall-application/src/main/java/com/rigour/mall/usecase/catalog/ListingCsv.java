package com.rigour.mall.usecase.catalog;

import com.rigour.mall.foundation.BizException;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;

/** 按在售商品十列模板解析 CSV，只提取主档匹配条件、售卖方式和状态，保护价格、供应商及库存。 */
final class ListingCsv {
    private ListingCsv() {}

    static List<ListingWorkbookRow> read(byte[] bytes, Map<String, Map<String, String>> labels) {
        String content = decode(bytes);
        if (content.indexOf('\0') >= 0) {
            throw BizException.badRequest("CSV 文件包含无效字符，请按模板另存为 UTF-8 CSV");
        }
        // RFC 4180 保留空行，双引号内的逗号、引号和换行均属于原单元格。错误行号与表格软件一致。
        try (var parser = CSVFormat.RFC4180.parse(new StringReader(content))) {
            var records = parser.iterator();
            if (!records.hasNext() || !records.next().stream().map(String::strip).toList()
                    .equals(ListingWorkbook.TEMPLATE_COLUMNS)) {
                throw BizException.badRequest("请保留在售商品 CSV 模板的十列表头和顺序");
            }
            var rows = new ArrayList<ListingWorkbookRow>();
            while (records.hasNext()) {
                CSVRecord row = records.next();
                if (row.stream().allMatch(String::isBlank) || ListingWorkbook.SAMPLE_LABEL.equals(cell(row, 0))) {
                    continue;
                }
                if (rows.size() == ListingWorkbook.MAX_ROWS) {
                    throw BizException.badRequest("每次最多导入 500 个非空数据行");
                }
                int number = Math.toIntExact(row.getRecordNumber());
                try {
                    validateCells(row);
                    var patch = ListingWorkbook.patch(cell(row, 0), cell(row, 4), cell(row, 8), cell(row, 9), labels);
                    rows.add(new ListingWorkbookRow(number, null, patch, null));
                } catch (BizException invalidRow) {
                    rows.add(new ListingWorkbookRow(number, null, null, invalidRow.getMessage()));
                }
            }
            if (rows.isEmpty()) {
                throw BizException.badRequest("导入模板没有可处理的数据行，请填写实际商品");
            }
            return List.copyOf(rows);
        } catch (IOException | UncheckedIOException malformed) {
            throw BizException.badRequest("CSV 格式无效，请检查引号和分隔符");
        }
    }

    private static String decode(byte[] bytes) {
        // 明确带 UTF-8 标记的文件禁止回退。无标记时兼容中文 WPS 保存的 GBK / GB18030，不替换损坏字符。
        boolean bom = bytes.length >= 3 && bytes[0] == (byte) 0xef && bytes[1] == (byte) 0xbb && bytes[2] == (byte) 0xbf;
        try {
            var data = ByteBuffer.wrap(bytes);
            if (bom) {
                return StandardCharsets.UTF_8.newDecoder().decode(data.position(3)).toString();
            }
            try {
                return StandardCharsets.UTF_8.newDecoder().decode(data).toString();
            } catch (CharacterCodingException nonUtf8) {
                return Charset.forName("GB18030").newDecoder().decode(data.rewind()).toString();
            }
        } catch (CharacterCodingException malformed) {
            throw BizException.badRequest("CSV 编码无效，请另存为 UTF-8 或 GB18030 文件");
        }
    }

    private static void validateCells(CSVRecord row) {
        for (int index = 0; index < row.size(); index++) {
            String value = cell(row, index);
            if (value.isEmpty()) {
                continue;
            }
            if (index >= ListingWorkbook.TEMPLATE_COLUMNS.size()) {
                throw BizException.badRequest("数据行含模板以外的字段");
            }
            if ("=+-@".indexOf(value.charAt(0)) >= 0) {
                throw BizException.badRequest("导入单元格不能使用公式");
            }
        }
    }

    private static String cell(CSVRecord row, int index) {
        return index < row.size() ? row.get(index).strip() : "";
    }
}
