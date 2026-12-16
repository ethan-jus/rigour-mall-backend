package com.rigour.mall.web.mini.finance;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 限定财务原件响应类型，旧文件或异常文件名不能变成可执行网页。 */
class MiniInvoiceDownloadTest {
    @ParameterizedTest
    @CsvSource({"门店原件.PDF,application/pdf", "发票.png,image/png", "附件.jpg,image/jpeg",
            "附件.JPEG,image/jpeg", "新票.webp,image/webp", "发票.pdf.html,application/octet-stream"})
    void onlyInvoiceFormatsHaveAnExplicitContentType(String fileName, String expected) {
        assertThat(MiniInvoiceQueryController.contentType(fileName)).isEqualTo(expected);
    }
}
