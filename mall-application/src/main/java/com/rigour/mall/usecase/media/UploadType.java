package com.rigour.mall.usecase.media;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import org.springframework.web.multipart.MultipartFile;

/** 管理端上传文件的格式及内容校验。 */
public enum UploadType {
    /** JPEG 照片，检查图像起止标记。 */
    JPEG("image/jpeg", "jpg"),
    /** PNG 位图，检查文件标记、图像头和结束块。 */
    PNG("image/png", "png"),
    /** WebP 位图，检查 RIFF 长度、WebP 标记和首个图像块。 */
    WEBP("image/webp", "webp"),
    /** 电子票据及文档。 */
    PDF("application/pdf", "pdf");

    private static final long MAX_BYTES = 8L * 1024 * 1024;

    private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private static final byte[] PNG_END = {0, 0, 0, 0, 73, 69, 78, 68, (byte) 174, 66, 96, (byte) 130};
    /** 该图片格式对应的 HTTP 媒体类型。 */
    private final String contentType;
    /** 保存为 COS 对象时使用的标准扩展名。 */
    private final String extension;

    UploadType(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public String contentType() {
        return contentType;
    }

    public String extension() {
        return extension;
    }

    public static UploadType validate(MultipartFile file, boolean allowPdf) {
        return validate(file, allowPdf, MAX_BYTES);
    }

    /** 仅开票原件支持 20 MiB PDF，其他图片继续使用 8 MiB 上限。 */
    public static UploadType invoice(MultipartFile file) {
        return validate(file, true, 20L * 1024 * 1024);
    }

    private static UploadType validate(MultipartFile file, boolean allowPdf, long pdfLimit) {
        if (file.isEmpty()) throw BizException.badRequest("请选择非空文件");
        long limit = fromContentType(file.getContentType()) == PDF ? pdfLimit : MAX_BYTES;
        if (file.getSize() > limit) {
            throw new BizException(ErrorCode.PAYLOAD_TOO_LARGE, "单个文件不能超过 " + (limit >> 20) + " MiB");
        }
        var type = fromContentType(file.getContentType());
        if (type != null && (type != PDF || allowPdf)) {
            try (InputStream stream = file.getInputStream()) {
                if (type.validContent(stream, file.getSize())) return type;
            } catch (IOException e) {
                throw BizException.badRequest("文件读取失败，请重新选择");
            }
        }
        if (allowPdf) throw BizException.badRequest("请选择有效的 JPG、PNG、WebP 图片或 PDF 文件");
        throw new BizException(ErrorCode.INVALID_IMAGE, "图片内容与 JPEG、PNG 或 WebP 文件格式不符");
    }

    public String displayName(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null) return "upload." + extension;
        String path = name.replace('\\', '/');
        var safe = new StringBuilder();
        path.substring(path.lastIndexOf('/') + 1).codePoints().filter(cp -> !Character.isISOControl(cp))
                .limit(160).forEach(safe::appendCodePoint);
        String leaf = safe.toString().strip();
        return leaf.isEmpty() ? "upload." + extension : leaf;
    }

    private static UploadType fromContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        return switch (contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT)) {
            case "image/jpeg" -> JPEG;
            case "image/png" -> PNG;
            case "image/webp" -> WEBP;
            case "application/pdf" -> PDF;
            default -> null;
        };
    }

    private boolean validContent(InputStream input, long sizeBytes) throws IOException {
        byte[] header = input.readNBytes(32);
        return switch (this) {
            case JPEG -> header.length >= 4 && header[0] == (byte) 0xff && header[1] == (byte) 0xd8
                    && header[2] == (byte) 0xff
                    && hasTail(input, header, sizeBytes, new byte[]{(byte) 0xff, (byte) 0xd9});
            case PNG -> header.length >= 29 && sizeBytes >= 45
                    && Arrays.equals(header, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length)
                    && ByteBuffer.wrap(header, 8, 4).getInt() == 13 && matches(header, 12, "IHDR")
                    && ByteBuffer.wrap(header, 16, 4).getInt() > 0 && ByteBuffer.wrap(header, 20, 4).getInt() > 0
                    && hasTail(input, header, sizeBytes, PNG_END);
            case PDF -> matches(header, 0, "%PDF-");
            case WEBP -> validWebp(header, sizeBytes);
        };
    }

    private static boolean hasTail(InputStream input, byte[] header, long sizeBytes, byte[] expected)
            throws IOException {
        long tailStart = sizeBytes - expected.length;
        if (tailStart < 0) {
            return false;
        }
        if (sizeBytes <= header.length) {
            return Arrays.equals(header, (int) tailStart, (int) sizeBytes, expected, 0, expected.length);
        }
        if (tailStart < header.length) {
            int prefixBytes = header.length - (int) tailStart;
            return Arrays.equals(header, (int) tailStart, header.length, expected, 0, prefixBytes)
                    && Arrays.equals(input.readNBytes(expected.length - prefixBytes),
                            Arrays.copyOfRange(expected, prefixBytes, expected.length))
                    && input.read() == -1;
        }
        input.skipNBytes(tailStart - header.length);
        return Arrays.equals(input.readNBytes(expected.length), expected) && input.read() == -1;
    }

    private static boolean validWebp(byte[] header, long sizeBytes) {
        if (header.length < 25 || !matches(header, 0, "RIFF") || !matches(header, 8, "WEBP")) {
            return false;
        }
        var bytes = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        long riffBytes = Integer.toUnsignedLong(bytes.getInt(4));
        long firstChunkBytes = Integer.toUnsignedLong(bytes.getInt(16));
        if (riffBytes + 8 != sizeBytes || 20 + firstChunkBytes + (firstChunkBytes & 1) > sizeBytes) {
            return false;
        }
        if (matches(header, 12, "VP8 ")) {
            return firstChunkBytes >= 10 && header.length >= 30
                    && header[23] == (byte) 0x9d && header[24] == 1 && header[25] == 0x2a;
        }
        if (matches(header, 12, "VP8L")) {
            return firstChunkBytes >= 5 && header[20] == 0x2f;
        }
        return matches(header, 12, "VP8X") && firstChunkBytes == 10 && sizeBytes >= 38;
    }

    private static boolean matches(byte[] bytes, int offset, String expected) {
        byte[] marker = expected.getBytes(StandardCharsets.US_ASCII);
        return offset + marker.length <= bytes.length
                && Arrays.equals(bytes, offset, offset + marker.length, marker, 0, marker.length);
    }
}
