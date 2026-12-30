package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.trade.api.TradeError;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

/** 每份原件独立嵌入所用字形。只排版服务端已核实的纯文本和图片，不加载 HTML 或外链。 */
final class SignedContractPdf implements AutoCloseable {
    private static final String FONT = "/fonts/ttf/NotoSansSC/NotoSansSC-Regular.ttf";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", Locale.ROOT)
            .withZone(ZoneId.of("Asia/Shanghai"));
    private static final int MARGIN = 48;
    private static final int SIGN_WIDTH = 240;
    private static final int SIGN_HEIGHT = 84;
    private static final int WIDTH = (int) PDRectangle.A4.getWidth() - 2 * MARGIN;
    private final PDDocument document;
    private final PDType0Font font;
    private final String contractNo;
    private PDPageContentStream page;
    private int y;

    private SignedContractPdf(PDDocument document, String contractNo) throws IOException {
        this.document = document;
        this.contractNo = contractNo;
        try (var stream = SignedContractPdf.class.getResourceAsStream(FONT)) {
            if (stream == null) {
                throw new IOException("合同字体缺失");
            }
            font = PDType0Font.load(document, stream);
        }
    }

    static boolean available() {
        return SignedContractPdf.class.getResource(FONT) != null;
    }

    static byte[] create(String contractNo, String title, String content, String signer, Instant signedAt,
                         BufferedImage signature, BufferedImage seal) {
        try (var doc = new PDDocument()) {
            try (var pdf = new SignedContractPdf(doc, contractNo)) {
                pdf.write(title, 17);
                pdf.y -= 10;
                pdf.write(content, 11);
                pdf.sign(signer, signedAt, signature, seal);
            }
            var result = new ByteArrayOutputStream();
            doc.save(result);
            return result.toByteArray();
        } catch (IOException | IllegalArgumentException error) {
            // 字体无法覆盖正文时禁止删字或替换后签署。底层异常可能含正文字符。
            throw TradeError.SIGNED_PDF_FAILED.exception();
        }
    }

    private void newPage() throws IOException {
        close();
        var next = new PDPage(PDRectangle.A4);
        document.addPage(next);
        page = new PDPageContentStream(document, next);
        y = (int) PDRectangle.A4.getHeight() - MARGIN;
        text("账期采购合同    " + contractNo, MARGIN, y, 9);
        text("第 " + document.getNumberOfPages() + " 页", WIDTH - 4, y, 9);
        rule(y - 9);
        y -= 39;
    }

    private void write(String source, int size) throws IOException {
        for (String paragraph : source.replace("\t", "    ").split("\\R", -1)) {
            float width = 0;
            int start = 0;
            for (int i = 0; i < paragraph.length();) {
                int end = i + Character.charCount(paragraph.codePointAt(i));
                float advance = font.getStringWidth(paragraph.substring(i, end)) * size / 1000;
                if (width + advance > WIDTH) {
                    line(paragraph.substring(start, i), size);
                    width = 0;
                    start = i;
                }
                width += advance;
                i = end;
            }
            line(paragraph.substring(start), size);
        }
    }

    private void line(String content, int size) throws IOException {
        if (page == null || y < MARGIN) {
            newPage();
        }
        text(content, MARGIN, y, size);
        y -= size + 7;
    }

    // 签名框等比容纳整幅画布后，短边至少保留 1 个 PDF 点。解码前排除超长像素行或列。
    static boolean visibleCanvas(int width, int height) {
        return width <= (long) SIGN_WIDTH * height && height <= (long) SIGN_HEIGHT * width;
    }

    private void sign(String userNo, Instant at, BufferedImage signature, BufferedImage seal) throws IOException {
        if (y < MARGIN + 143) {
            newPage();
        }
        rule(y);
        text("实际下单人手写签名    " + userNo, MARGIN, y - 24, 10);
        text("签署时间    " + TIME.format(at) + "（北京时间）", MARGIN, y - 44, 10);
        float scale = Math.min((float) SIGN_WIDTH / signature.getWidth(), (float) SIGN_HEIGHT / signature.getHeight());
        float width = signature.getWidth() * scale;
        float height = signature.getHeight() * scale;
        page.drawImage(LosslessFactory.createFromImage(document, forPdf(signature)),
                MARGIN + (SIGN_WIDTH - width) / 2, y - 143 + (SIGN_HEIGHT - height) / 2, width, height);
        if (seal != null) {
            float ratio = 102f / Math.max(seal.getWidth(), seal.getHeight());
            page.drawImage(LosslessFactory.createFromImage(document, seal), MARGIN + WIDTH - 110, y - 130,
                    seal.getWidth() * ratio, seal.getHeight() * ratio);
        }
    }

    // 只缩小 PDF 内嵌副本，限制大画布的编码开销。独立签名文件及摘要始终使用原始 PNG。
    private static BufferedImage forPdf(BufferedImage image) throws IOException {
        double scale = Math.min(SIGN_WIDTH * 10d / image.getWidth(), SIGN_HEIGHT * 10d / image.getHeight());
        if (scale >= 1) return image;
        int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
        var scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        var graphics = scaled.createGraphics();
        try {
            var copy = image.getScaledInstance(width, height, Image.SCALE_AREA_AVERAGING);
            if (!graphics.drawImage(copy, 0, 0, null)) throw new IOException("手签图片未完整绘制");
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private void rule(int height) throws IOException {
        page.setLineWidth(0.5f);
        page.setStrokingColor(0.72f);
        page.moveTo(MARGIN, height);
        page.lineTo(MARGIN + WIDTH, height);
        page.stroke();
    }

    private void text(String content, int x, int baseline, int size) throws IOException {
        page.beginText();
        page.setFont(font, size);
        page.newLineAtOffset(x, baseline);
        page.showText(content);
        page.endText();
    }

    @Override
    public void close() throws IOException {
        if (page != null) {
            page.close();
            page = null;
        }
    }
}
