package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.trade.api.TradeError;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class SignedContractArchiveTest {
    private static final Instant AT = Instant.parse("2026-08-01T16:01:02Z");
    private static final Owner OWNER = new Owner("contract_signed", 32);
    private final FileStorage storage = mock(FileStorage.class);
    private final CosObjectStorage objects = mock(CosObjectStorage.class);
    private final SignedContractArchive archive = new SignedContractArchive(storage, objects);

    @ParameterizedTest
    @CsvSource({"1200,420", "2400,840", "900,280", "320,720", "3000,1200"})
    void keepsOriginalPngAndFitsSignatureInsidePdfWithoutStretching(int width, int height) throws Exception {
        when(objects.privateFilesConfigured()).thenReturn(true);
        assertThat(archive.ready()).isTrue();
        var strokes = png(width, height, 100);
        var stamp = png(80, 70, 50);
        doAnswer(invocation -> {
            invocation.getArgument(1, OutputStream.class).write(stamp);
            return null;
        }).when(objects).readContractSeal(eq("seal.png"), any());
        Map<String, byte[]> bytes = new HashMap<>();
        when(storage.upload(any(), any())).thenAnswer(invocation -> {
            var upload = invocation.getArgument(0, FileStorage.Upload.class);
            assertThat(upload.bucket()).isEqualTo(FileStorage.Bucket.PRIVATE);
            assertThat(upload.owner()).isEqualTo(OWNER);
            assertThat(upload.uploader()).isEqualTo(FileStorage.Uploader.CUSTOMER);
            assertThat(upload.uploaderId()).isEqualTo(42);
            var content = invocation.getArgument(1, InputStream.class).readAllBytes();
            assertThat(upload.size()).isEqualTo(content.length);
            bytes.put(upload.mimeType(), content);
            return metadata(bytes.size(), upload.originalName(), content);
        });
        var text = "第一条  账期 15 天，应付金额 ¥188.50。\n" + "合同测试".repeat(550) + "\n末条  按下单日起算。";
        var saved = archive.store("HT32", "账期采购合同", text, 42, "TEST42", AT,
                "data:image/png;base64," + encode(strokes), "seal.png");
        assertThat(saved.signatureFileKey()).isEqualTo("private/signature.png");
        assertThat(saved.documentFileKey()).isEqualTo("private/contract.pdf");
        assertThat(bytes.get("image/png")).isEqualTo(strokes);
        assertThat(saved.signatureSha256()).isEqualTo(hash(strokes));
        assertThat(saved.documentSha256()).isEqualTo(hash(bytes.get("application/pdf")));
        try (var document = Loader.loadPDF(bytes.get("application/pdf"))) {
            assertThat(document.getNumberOfPages()).isGreaterThan(1);
            var textBody = new PDFTextStripper().getText(document);
            assertThat(textBody).contains("HT32", "TEST42", "2026-08-02 00:01:02", "北京时间", "¥188.50",
                    "按下单日起算", "实际下单人手写签名").doesNotContain("private/", "seal.png", "base64");
            var first = document.getPage(0).getResources();
            assertThat(first.getFont(first.getFontNames().iterator().next()).isEmbedded()).isTrue();
            var last = document.getPage(document.getNumberOfPages() - 1);
            assertThat(last.getResources().getXObjectNames()).hasSize(2);
            assertSignaturePlacement(last, width, height);
        }
    }

    private static void assertSignaturePlacement(PDPage page, int width, int height) throws Exception {
        var tokens = new PDFStreamParser(page).parse();
        // 签名先于章绘制。读取 PDF 实际写入的第一组图像变换矩阵。
        int i = tokens.indexOf(Operator.getOperator("cm"));
        assertThat(i).isGreaterThanOrEqualTo(6);
        float w = ((COSNumber) tokens.get(i - 6)).floatValue();
        float h = ((COSNumber) tokens.get(i - 3)).floatValue();
        float x = ((COSNumber) tokens.get(i - 2)).floatValue();
        assertThat(w / h).isCloseTo((float) width / height, within(0.001f));
        assertThat(Math.max(w / 240f, h / 84f)).isCloseTo(1f, within(0.001f));
        assertThat(x + w / 2).isCloseTo(48f + 120f, within(0.001f));
    }

    @Test
    void rejectsExcessivePixelsEvenForCompactPngBeforeWriting() throws Exception {
        when(objects.privateFilesConfigured()).thenReturn(true);
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4097, 4096, BufferedImage.TYPE_BYTE_BINARY), "png", out);
        assertThat(out.size()).isLessThan(2 * 1024 * 1024);
        assertThatThrownBy(() -> store(encode(out.toByteArray()))).isInstanceOfSatisfying(BizException.InvalidField.class, error -> {
            assertThat(error.reason()).isEqualTo(TradeError.SIGNATURE_FORMAT_INVALID);
            assertThat(error.field()).isEqualTo("signaturePngBase64");
        });
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @CsvSource({"32,1,true", "1,32,false", "32,32,true", "32,32,false"})
    void rejectsSingleRowOrColumnOfInk(int width, int height, boolean horizontal) throws Exception {
        when(objects.privateFilesConfigured()).thenReturn(true);
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 16; i++) image.setRGB(horizontal ? i : 0, horizontal ? 0 : i, 0xff000000);
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        assertThatThrownBy(() -> store(encode(out.toByteArray())))
                .isInstanceOfSatisfying(BizException.InvalidField.class,
                        error -> assertThat(error.reason()).isEqualTo(TradeError.SIGNATURE_REQUIRED));
        verifyNoInteractions(storage);
    }

    @Test
    void rejectsCanvasesThatCollapseToLessThanOnePointInThePdf() {
        assertThat(SignedContractPdf.visibleCanvas(2400, 10)).isTrue();
        assertThat(SignedContractPdf.visibleCanvas(2401, 10)).isFalse();
        assertThat(SignedContractPdf.visibleCanvas(10, 840)).isTrue();
        assertThat(SignedContractPdf.visibleCanvas(10, 841)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void refusesInvalidInkAndMalformedOrOversizedPngBeforeAnyStorageWrite(int scale) throws Exception {
        when(objects.privateFilesConfigured()).thenReturn(true);
        var original = png(1200 * scale, 420 * scale, 50);
        var altered = original.clone();
        altered[33] ^= 1;
        for (var image : List.of("invalid", "data:image/jpeg;base64," + encode(original),
                encode(png(1200 * scale, 420 * scale, 0)), encode(png(1200 * scale, 420 * scale, 1)),
                encode(Arrays.copyOf(original, original.length + 9)), encode(altered),
                encode(Arrays.copyOf(original, original.length - 1)), encode(new byte[2097153]))) {
            assertThatThrownBy(() -> store(image)).isInstanceOf(BizException.InvalidField.class);
        }
        verifyNoInteractions(storage);
    }

    @Test
    void missingConfigurationMissingSealOrActiveTransactionCannotCreateEvidence() throws Exception {
        var png = encode(png(1200, 420, 50));
        assertThat(archive.ready()).isFalse();
        assertThatThrownBy(() -> store(png)).isInstanceOf(BizException.class);
        when(objects.privateFilesConfigured()).thenReturn(true);
        assertThatThrownBy(() -> archive.store("HT32", "测试", "正文", 42, "TEST42", AT, png, "missing"))
                .isInstanceOf(BizException.class).hasMessageContaining("电子章");
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThatThrownBy(() -> store(png)).isInstanceOf(IllegalStateException.class);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        verifyNoInteractions(storage);
    }

    @Test
    void secondUploadFailureOnlyRemovesNewSignature() throws Exception {
        when(objects.privateFilesConfigured()).thenReturn(true);
        var png = png(1200, 420, 50);
        when(storage.upload(any(), any())).thenReturn(metadata(1, "signature.png", png))
                .thenThrow(BizException.stateConflict("模拟存储中断"));
        assertThatThrownBy(() -> store(encode(png))).isInstanceOf(BizException.class).hasMessage("模拟存储中断");
        verify(storage).delete(OWNER, 1);
    }

    @Test
    void rollbackNeverDeletesTheOtherConcurrentUpload() throws Exception {
        var first = metadata(1, "signature.png", new byte[]{1});
        var second = metadata(2, "contract.pdf", new byte[]{2});
        var other = metadata(3, "other.pdf", new byte[]{3});
        when(storage.list(OWNER)).thenReturn(List.of(first, second, other));
        archive.discard("HT32", new ArchivedSignature(first.objectKey(), second.objectKey(), first.sha256(), second.sha256()));
        verify(storage).delete(OWNER, 1);
        verify(storage).delete(OWNER, 2);
        verify(storage, never()).delete(OWNER, 3);
    }

    private ArchivedSignature store(String signature) {
        return archive.store("HT32", "合同", "正文", 42, "TEST42", AT, signature, null);
    }

    private static Metadata metadata(long id, String name, byte[] bytes) throws Exception {
        return new Metadata(id, FileStorage.Bucket.PRIVATE, "private/" + name, name,
                name.endsWith(".png") ? "image/png" : "application/pdf", bytes.length,
                hash(bytes), FileStorage.Uploader.CUSTOMER, 42, AT);
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static String encode(byte[] png) {
        return Base64.getEncoder().encodeToString(png);
    }

    // 合成几何折线，测试不接触会员签名或企业章。
    private static byte[] png(int width, int height, int length) throws Exception {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < length; x++) {
            image.setRGB(x, 10 + x % 15, 0xff201a2e);
        }
        var output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
