package com.rigour.mall.usecase.catalog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** 在售商品效果图接受的二进制图片格式。 */
enum ListingImageType {
    /** JPEG 照片，检查图像起止标记。 */
    JPEG("image/jpeg", "jpg"),
    /** PNG 位图，检查文件标记、图像头和结束块。 */
    PNG("image/png", "png"),
    /** WebP 位图，检查 RIFF 长度、WebP 标记和首个图像块。 */
    WEBP("image/webp", "webp");

    private static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private static final byte[] PNG_END = {0, 0, 0, 0, 73, 69, 78, 68, (byte) 174, 66, 96, (byte) 130};
    /** 该图片格式对应的 HTTP 媒体类型。 */
    private final String contentType;
    /** 保存为 COS 对象时使用的标准扩展名。 */
    private final String extension;

    ListingImageType(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    String contentType() {
        return contentType;
    }

    String extension() {
        return extension;
    }

    static ListingImageType fromContentType(String contentType) {
        if (contentType == null) {
            return null;
        }
        return switch (contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT)) {
            case "image/jpeg" -> JPEG;
            case "image/png" -> PNG;
            case "image/webp" -> WEBP;
            default -> null;
        };
    }

    boolean validContent(InputStream input, long sizeBytes) throws IOException {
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
        return Arrays.equals(bytes, offset, offset + marker.length, marker, 0, marker.length);
    }
}
