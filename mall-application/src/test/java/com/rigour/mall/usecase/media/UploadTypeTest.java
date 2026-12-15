package com.rigour.mall.usecase.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class UploadTypeTest {
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9YgdVd0AAAAASUVORK5CYII=");

    @Test
    void validatesImageContentAndDeclaredType() {
        var image = new MockMultipartFile("file", "test.png", "image/png", PNG);
        assertThat(UploadType.validate(image, false)).isEqualTo(UploadType.PNG);
        assertThat(UploadType.validate(image, true)).isEqualTo(UploadType.PNG);
        var truncated = new MockMultipartFile("file", "test.png", "image/png", Arrays.copyOf(PNG, PNG.length - 1));
        var mismatch = new MockMultipartFile("file", "test.jpg", "image/jpeg", PNG);
        assertThatThrownBy(() -> UploadType.validate(truncated, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> UploadType.validate(mismatch, true)).isInstanceOf(BizException.class);
    }

    @Test
    void onlyAllowsPdfForAttachments() {
        var pdf = new MockMultipartFile("file", "doc.pdf", "application/pdf",
                "%PDF-1.7\n%%EOF".getBytes(StandardCharsets.US_ASCII));
        var shortFile = new MockMultipartFile("file", "doc.pdf", "application/pdf", new byte[2]);
        assertThat(UploadType.validate(pdf, true)).isEqualTo(UploadType.PDF);
        assertThatThrownBy(() -> UploadType.validate(pdf, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> UploadType.validate(shortFile, true)).isInstanceOf(BizException.class);
    }

    @Test
    void rejectsEmptyAndOversizeFiles() {
        var empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);
        var large = new MockMultipartFile("file", "b.png", "image/png", new byte[8 * 1024 * 1024 + 1]);
        assertThatThrownBy(() -> UploadType.validate(empty, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> UploadType.validate(large, true))
                .isInstanceOfSatisfying(BizException.class, ex -> assertThat(ex.httpStatus()).isEqualTo(413));
    }
}
