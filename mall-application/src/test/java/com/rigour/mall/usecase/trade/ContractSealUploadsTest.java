package com.rigour.mall.usecase.trade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.integration.cos.CosObjectStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class ContractSealUploadsTest {
    @Test
    void validatesPngHeaderSizeExtensionAndPixelData() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        byte[] png = bytes.toByteArray();
        ContractSealUploads.validate(file("seal.PNG", png));
        assertThatThrownBy(() -> ContractSealUploads.validate(file("seal.jpg", png))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> ContractSealUploads.validate(file("seal.png", new byte[8 * 1024 * 1024 + 1])))
                .isInstanceOf(BizException.class);
        Arrays.fill(png, 33, png.length - 12, (byte) 0);
        assertThatThrownBy(() -> ContractSealUploads.validate(file("seal.png", png))).isInstanceOf(BizException.class);
    }

    @Test
    void privateUrlsAreRenewedOnEveryRead() {
        var storage = mock(CosObjectStorage.class);
        when(storage.signPrivateGet("dev/contract/seal.png")).thenReturn("first", "second");
        var files = new OrderContractFiles(storage);
        assertThat(files.sealUrl(null)).isNull();
        assertThat(files.sealUrl("dev/contract_signed/seal.png")).isNull();
        assertThat(files.sealUrl("dev/contract/seal.png")).isEqualTo("first");
        assertThat(files.sealUrl("dev/contract/seal.png")).isEqualTo("second");
    }

    private MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "image/png", bytes);
    }
}
