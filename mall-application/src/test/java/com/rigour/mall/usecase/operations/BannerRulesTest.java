package com.rigour.mall.usecase.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.operations.api.Banners.Banner;
import com.rigour.mall.operations.api.Banners.Draft;
import com.rigour.mall.operations.api.Banners.Phase;
import com.rigour.mall.operations.api.Banners.Status;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class BannerRulesTest {
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final LocalDateTime END = START.plusHours(1);

    @Test
    void includesStartExcludesEndWithoutChangingPublication() {
        var row = new Banner(1, "活动", null, "规则", "ALL_CATEGORIES", null, null, START, END,
                2L, "key", false, true, START, 1, 1, START, null, true);
        assertThat(row.phase(START.minusSeconds(1), true)).isEqualTo(Phase.SCHEDULED);
        assertThat(row.phase(START, true)).isEqualTo(Phase.ACTIVE);
        assertThat(row.phase(END.minusSeconds(1), true)).isEqualTo(Phase.ACTIVE);
        assertThat(row.phase(END, true)).isEqualTo(Phase.ENDED);
        assertThat(row.phase(START, false)).isEqualTo(Phase.INVALID);
        assertThat(row.status()).isEqualTo(Status.ENABLED);
    }

    @Test
    void validatesTextCodePointsAndStrictTargetShapes() {
        String text = "🎱".repeat(20000);
        assertThat(new Draft("中".repeat(100), "副".repeat(300), text, "LISTING", "C", "S", START, END)
                .invalidField()).isNull();
        for (String content : new String[] {" ", text + "中", "<script>x</script>", "![图](https://example.org)"}) {
            assertThat(new Draft("标题", null, content, "CATEGORY", "C", null, START, END).invalidField())
                    .isEqualTo("content");
        }
        assertThat(new Draft("活动", null, "正文", "ALL_CATEGORIES", "C", null, START, END).invalidField())
                .isEqualTo("categoryCode");
        assertThat(new Draft("活动", null, "正文", "CATEGORY", "C", "S", START, END).invalidField())
                .isEqualTo("saleProductNo");
        for (var end : new LocalDateTime[] {START, START.minusDays(1), null}) {
            assertThat(new Draft("活动", null, "正文", "ALL_CATEGORIES", null, null, START, end).invalidField())
                    .isEqualTo("endAt");
        }
    }

    @Test
    void rejectsTruncationEvenWhenImageIoCanRecoverPixels() throws Exception {
        for (var type : new String[] {"jpeg", "png", "webp"}) {
            var out = new ByteArrayOutputStream();
            if (type.equals("webp")) {
                out.write(Base64.getDecoder().decode(
                        "UklGRjoAAABXRUJQVlA4IC4AAACQAQCdASoEAAMAAUAmJaACdLoAA5gA/vtV4/+lwf/S4P/pcH/pcH8bss4bpAAA"));
            } else {
                ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), type, out);
            }
            byte[] bytes = out.toByteArray();
            assertThat(BannerImages.decode(bytes)).isEqualTo("image/" + type);
            assertThatThrownBy(() -> BannerImages.decode(Arrays.copyOf(bytes, bytes.length - 2)))
                    .isInstanceOf(BannerFieldError.class);
        }
        var oversized = new MockMultipartFile("image", new byte[8 * 1024 * 1024 + 1]);
        assertThatThrownBy(() -> new BannerImages(null, null).upload(1, 2, oversized))
                .isInstanceOf(BannerFieldError.class).hasMessageContaining("8 MiB");
    }
}
