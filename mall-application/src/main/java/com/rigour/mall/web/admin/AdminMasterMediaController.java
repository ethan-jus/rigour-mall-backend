package com.rigour.mall.web.admin;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.FileStorage.Upload;
import com.rigour.mall.foundation.FileStorage.Uploader;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.integration.cos.CosObjectStorage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 主数据受控媒体上传与预览接口（品类图标、商品效果图走公桶 COS；供应商资质证照走私桶 COS）。
 */
@Tag(name = "主数据文件上传", description = "品类图标、商品效果图公桶上传与供应商资质私桶上传")
@RestController
@RequestMapping("/api/admin/v1/master-media")
public class AdminMasterMediaController {
    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final String SUPPLIER_CERT_DOMAIN = "supplier_cert";
    private static final long SUPPLIER_CERT_POOL_OWNER = 1L;

    public record PublicImageResponse(String fileKey, String url, String fileName, String contentType, long sizeBytes) {}

    public record PrivateCertResponse(
            long fileId, String fileKey, String fileName, String contentType, long sizeBytes, String downloadUrl) {}

    private final CosObjectStorage cos;
    private final FileStorage fileStorage;
    private final StaffPlatform staff;

    public AdminMasterMediaController(CosObjectStorage cos, FileStorage fileStorage, StaffPlatform staff) {
        this.cos = cos;
        this.fileStorage = fileStorage;
        this.staff = staff;
    }

    @Operation(summary = "上传主数据公开图片（品类图 / 商品效果图）至公桶 COS")
    @PostMapping(path = "/public-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyAuthority('categories.create','categories.edit','products.create','products.edit')")
    public PublicImageResponse uploadPublicImage(
            @RequestAttribute Actor actor,
            @RequestPart("file") MultipartFile file) {
        byte[] bytes = readBytes(file);
        DetectedType type = detectImage(bytes, file.getContentType());
        String key = cos.newPublicImageKey(type.extension());
        String url = cos.publicImageUrl(key)
                .orElseThrow(() -> new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "公开图片存储未启用或交付地址不可用"));
        cos.putPublicImage(key, type.mime(), bytes.length, () -> new ByteArrayInputStream(bytes));
        String fileName = safeName(file.getOriginalFilename(), "image." + type.extension());
        staff.record(actor, "主数据媒体", "上传公开图片", fileName, true);
        return new PublicImageResponse(key, url, fileName, type.mime(), bytes.length);
    }

    @Operation(summary = "解析公桶对象键对应的预览 URL")
    @GetMapping("/public-image-url")
    @PreAuthorize("isAuthenticated()")
    public Map<String, String> resolvePublicImageUrl(@RequestParam String key) {
        if (key == null || key.isBlank()) {
            return Map.of("url", "");
        }
        String url = cos.publicImageUrl(key.strip()).orElse("");
        return Map.of("url", url);
    }

    @Operation(summary = "上传供应商资质证照（图片或 PDF）至私桶 COS")
    @PostMapping(path = "/supplier-cert", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyAuthority('suppliers.create','suppliers.edit')")
    public PrivateCertResponse uploadSupplierCert(
            @RequestAttribute Actor actor,
            @RequestPart("file") MultipartFile file) {
        byte[] bytes = readBytes(file);
        DetectedType type = detectImageOrPdf(bytes, file.getContentType());
        String fileName = safeName(file.getOriginalFilename(), "cert." + type.extension());
        Owner owner = new Owner(SUPPLIER_CERT_DOMAIN, SUPPLIER_CERT_POOL_OWNER);
        var meta = fileStorage.upload(
                new Upload(Bucket.PRIVATE, owner, Uploader.STAFF, actor.access().id(), fileName, type.mime(), bytes.length),
                new ByteArrayInputStream(bytes));
        String url = fileStorage.downloadUrl(owner, meta.id());
        staff.record(actor, "供应商管理", "上传资质证照", fileName, true);
        return new PrivateCertResponse(meta.id(), "file:" + meta.id(), meta.originalName(), meta.mimeType(), meta.size(), url);
    }

    @Operation(summary = "签发供应商私桶证照的短期预览/下载地址")
    @GetMapping("/supplier-cert/{fileId}/url")
    @PreAuthorize("hasAuthority('suppliers')")
    public Map<String, String> signSupplierCertUrl(@PathVariable long fileId) {
        Owner owner = new Owner(SUPPLIER_CERT_DOMAIN, SUPPLIER_CERT_POOL_OWNER);
        return Map.of("url", fileStorage.downloadUrl(owner, fileId));
    }

    private record DetectedType(String extension, String mime) {}

    private static byte[] readBytes(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请选择需要上传的文件");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new BizException(ErrorCode.PAYLOAD_TOO_LARGE, "单个文件不能超过 8 MiB");
        }
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw BizException.badRequest("读取上传文件失败，请重试");
        }
    }

    private static DetectedType detectImage(byte[] bytes, String contentType) {
        DetectedType detected = detectMagic(bytes, false);
        if (detected == null) {
            throw new BizException(ErrorCode.INVALID_IMAGE, "仅支持上传 JPG、PNG 或 WebP 格式图片");
        }
        return detected;
    }

    private static DetectedType detectImageOrPdf(byte[] bytes, String contentType) {
        DetectedType detected = detectMagic(bytes, true);
        if (detected == null) {
            throw BizException.badRequest("资质附件仅支持 JPG、PNG、WebP 图片或 PDF 文件");
        }
        return detected;
    }

    private static DetectedType detectMagic(byte[] b, boolean allowPdf) {
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return new DetectedType("jpg", "image/jpeg");
        }
        if (b.length >= 8
                && (b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return new DetectedType("png", "image/png");
        }
        if (b.length >= 12
                && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return new DetectedType("webp", "image/webp");
        }
        if (allowPdf && b.length >= 5
                && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') {
            return new DetectedType("pdf", "application/pdf");
        }
        return null;
    }

    private static String safeName(String original, String fallback) {
        if (original == null || original.isBlank()) {
            return fallback;
        }
        String leaf = original.replace('\\', '/');
        leaf = leaf.substring(leaf.lastIndexOf('/') + 1).strip();
        StringBuilder sb = new StringBuilder();
        leaf.codePoints().limit(160).filter(cp -> !Character.isISOControl(cp)).forEach(sb::appendCodePoint);
        String cleaned = sb.toString().strip();
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}
