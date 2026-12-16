package com.rigour.mall.usecase.operations;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Upload;
import com.rigour.mall.foundation.FileStorage.Uploader;
import com.rigour.mall.integration.cos.CosProperties;
import com.rigour.mall.operations.api.Banners.Banner;
import com.rigour.mall.operations.api.Banners.Image;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
class BannerImages {
    static final String DOMAIN = "banner";
    private static final long LIMIT = 8L * 1024 * 1024;
    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/png", "png", "image/jpeg", "jpg", "image/webp", "webp");

    private final FileStorage storage;
    private final CosProperties properties;

    BannerImages(FileStorage storage, CosProperties properties) {
        this.storage = storage;
        this.properties = properties;
    }

    Image upload(long id, long staffId, MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw invalid();
        }
        if (image.getSize() > LIMIT) {
            throw new BannerFieldError("image", ErrorCode.PAYLOAD_TOO_LARGE, "图片不得超过 8 MiB");
        }
        byte[] bytes;
        try {
            bytes = image.getBytes();
        } catch (IOException ex) {
            throw new BizException(ErrorCode.INVALID_IMAGE, "图片读取失败", ex);
        }
        String mime = decode(bytes);
        if (!properties.miniDisplayDomains().contains(DOMAIN)) {
            throw new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "未配置 Banner 公开文件域");
        }
        var request = new Upload(Bucket.PUBLIC, new Owner(DOMAIN, id), Uploader.STAFF, staffId,
                "banner." + EXTENSIONS.get(mime), mime, bytes.length);
        var saved = storage.upload(request, new ByteArrayInputStream(bytes));
        return new Image(saved.id(), saved.objectKey());
    }

    // 只从真实内容决定 MIME 和后缀。先读尺寸约束解码内存，避免小文件膨胀耗尽堆。
    static String decode(byte[] bytes) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw invalid();
            }
            var reader = readers.next();
            try {
                var mime = "image/" + reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!complete(mime, bytes)) {
                    throw invalid();
                }
                reader.setInput(input, false, true);
                reader.addIIOReadWarningListener((source, message) -> {
                    throw invalid();
                });
                if ((long) reader.getWidth(0) * reader.getHeight(0) > 32_000_000L) {
                    throw new BannerFieldError("image", "图片解码像素过多，请缩小后重试");
                }
                reader.read(0);
                return mime;
            } finally {
                reader.dispose();
            }
        } catch (BannerFieldError ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalid();
        }
    }

    // ImageIO 即使缺少 PNG 的 IEND 或 JPEG 的 EOI 也可能解出像素，额外核对完整边界。
    private static boolean complete(String mime, byte[] bytes) {
        int size = bytes.length;
        var buffer = ByteBuffer.wrap(bytes);
        return switch (mime) {
            case "image/jpeg" -> size > 4 && bytes[size - 2] == (byte) 0xff && bytes[size - 1] == (byte) 0xd9;
            case "image/webp" -> size >= 20 && buffer.order(ByteOrder.LITTLE_ENDIAN).getInt(4) == size - 8;
            case "image/png" -> validChunks(buffer.position(8));
            default -> false;
        };
    }

    private static boolean validChunks(ByteBuffer buffer) {
        var crc = new CRC32();
        while (buffer.remaining() >= 12) {
            int size = buffer.getInt();
            if (size < 0 || size > buffer.remaining() - 8) {
                return false;
            }
            crc.reset();
            crc.update(buffer.array(), buffer.position(), size + 4);
            int type = buffer.getInt();
            buffer.position(buffer.position() + size);
            if (buffer.getInt() != (int) crc.getValue()) {
                return false;
            }
            if (type == 0x49454e44) { // IEND
                return size == 0 && !buffer.hasRemaining();
            }
        }
        return false;
    }

    private static BannerFieldError invalid() {
        return new BannerFieldError("image", ErrorCode.INVALID_IMAGE, "请上传可完整解码的 JPEG、PNG 或 WebP 图片");
    }

    Map<Long, String> urls(List<Banner> rows) {
        Map<Owner, Long> references = new HashMap<>();
        for (var row : rows) {
            if (row.imageFileId() != null && row.id() > 0) {
                references.put(new Owner(DOMAIN, row.id()), row.imageFileId());
            }
        }
        var files = storage.publicFiles(DOMAIN, references);
        Map<Long, String> urls = new HashMap<>();
        for (var row : rows) {
            if (row.id() <= 0) {
                continue;
            }
            var file = files.get(new Owner(DOMAIN, row.id()));
            if (file != null && file.metadata().objectKey().equals(row.imageKey())
                    && EXTENSIONS.containsKey(file.metadata().mimeType()) && file.metadata().size() <= LIMIT
                    && file.metadata().uploader() == Uploader.STAFF && file.url().startsWith("https://")) {
                urls.put(row.id(), file.url());
            }
        }
        return urls;
    }
}
