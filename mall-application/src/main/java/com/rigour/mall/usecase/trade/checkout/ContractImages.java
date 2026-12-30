package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.trade.api.TradeError;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** 手签来自本次画布。这里仅检查格式、尺寸和可见笔迹，签署身份及合同绑定由交易用例验证。 */
final class ContractImages {
    private static final String DATA_URI = "data:image/png;base64,";
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    private ContractImages() {}

    record Handwriting(byte[] png, BufferedImage image) {}

    static Handwriting signature(String encoded) {
        if (encoded == null || encoded.length() > DATA_URI.length() + (MAX_BYTES + 2) / 3 * 4) {
            throw invalid();
        }
        String payload = encoded.startsWith(DATA_URI) ? encoded.substring(DATA_URI.length()) : encoded;
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(payload);
        } catch (IllegalArgumentException error) {
            throw invalid();
        }
        if (bytes.length > MAX_BYTES || !completePng(bytes)) {
            throw invalid();
        }
        var image = decode(bytes, true);
        checkInk(image);
        return new Handwriting(bytes, image);
    }

    static BufferedImage seal(byte[] png) {
        if (!completePng(png)) {
            throw invalidSeal();
        }
        return decode(png, false);
    }

    // ImageIO 不保证检查每个 CRC，也可能忽略尾随数据。原样保存前拒绝多帧、截断与附加内容。
    private static boolean completePng(byte[] png) {
        var data = ByteBuffer.wrap(png);
        if (png.length < 45 || data.getLong() != 0x89504E470D0A1A0AL || data.getInt(12) != 0x49484452) {
            return false;
        }
        var crc = new CRC32();
        while (data.remaining() >= 12) {
            int length = data.getInt();
            if (length < 0 || length > data.remaining() - 8) {
                return false;
            }
            crc.reset();
            crc.update(png, data.position(), length + 4);
            int type = data.getInt();
            data.position(data.position() + length);
            if (data.getInt() != (int) crc.getValue() || type == 0x6163544C) { // acTL
                return false;
            }
            if (type == 0x49454E44) { // IEND
                return length == 0 && !data.hasRemaining();
            }
        }
        return false;
    }

    private static BufferedImage decode(byte[] bytes, boolean handwriting) {
        var reader = ImageIO.getImageReadersByFormatName("PNG").next();
        try (var source = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(source, true, true);
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            // 先拦截超大画布再解码。高分辨率印章沿用管理端像素上限，仅为 PDF 按比例降采样。
            if (width <= 0 || height <= 0 || (long) width * height > 16_777_216
                    || (handwriting && !signatureCanvas(width, height))) {
                throw handwriting ? invalid() : invalidSeal();
            }
            var options = reader.getDefaultReadParam();
            if (!handwriting) {
                int step = Math.ceilDiv(Math.max(width, height), 1200);
                options.setSourceSubsampling(step, step, 0, 0);
            }
            return reader.read(0, options);
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException error) {
            throw handwriting ? invalid() : invalidSeal();
        } finally {
            reader.dispose();
        }
    }

    // 同一手签画布在桌面微信可导出双倍像素。只接受完整的宽高组合，按原图校验并归档。
    private static boolean signatureCanvas(int width, int height) {
        return (width == 1200 && height == 420) || (width == 2400 && height == 840);
    }

    private static void checkInk(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int minX = width;
        int minY = height;
        int maxX = -1;
        int maxY = -1;
        int ink = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = image.getRGB(x, y);
                if ((pixel >>> 24) < 128 || ((pixel >> 16 & 255) + (pixel >> 8 & 255) + (pixel & 255)) >= 3 * 180) {
                    continue;
                }
                ink++;
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
            }
        }
        // 与原型相同，笔迹至少跨越画布一边的 2%，拒绝空白、单点以及整幅涂黑。
        if (ink < 16 || ink > width * height / 2 || ((maxX - minX) * 50 < width && (maxY - minY) * 50 < height)) {
            throw TradeError.SIGNATURE_REQUIRED.field("signaturePngBase64");
        }
    }

    private static BizException invalid() {
        return TradeError.SIGNATURE_FORMAT_INVALID.field("signaturePngBase64");
    }

    private static BizException invalidSeal() {
        return TradeError.SEAL_UNREADABLE.exception();
    }
}
