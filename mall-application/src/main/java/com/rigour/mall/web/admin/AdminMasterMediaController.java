package com.rigour.mall.web.admin;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Bucket;
import com.rigour.mall.foundation.FileStorage.Upload;
import com.rigour.mall.foundation.FileStorage.Uploader;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.usecase.media.ClubLicenseFiles;
import com.rigour.mall.usecase.media.SupplierCertificateFiles;
import com.rigour.mall.usecase.media.UploadType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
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

    private final ClubLicenseFiles licenses;

    public record PublicImageResponse(String fileKey, String url, String fileName, String contentType, long sizeBytes) {}

    public record PrivateCertResponse(
            long fileId, String fileKey, String fileName, String contentType, long sizeBytes, String downloadUrl) {}

    private final CosObjectStorage cos;
    private final FileStorage fileStorage;
    private final StaffPlatform staff;
    private final SupplierCertificateFiles certificates;

    public AdminMasterMediaController(CosObjectStorage cos, FileStorage fileStorage, StaffPlatform staff,
            SupplierCertificateFiles certificates, ClubLicenseFiles licenses) {
        this.licenses = licenses;
        this.certificates = certificates;
        this.cos = cos;
        this.fileStorage = fileStorage;
        this.staff = staff;
    }

    @Operation(summary = "上传主数据公开图片（品类图 / 商品效果图 / 俱乐部门店照）至公桶 COS")
    @PostMapping(path = "/public-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyAuthority('categories.create','categories.edit','products.create','products.edit','clubs.create','clubs.edit')")
    public PublicImageResponse uploadPublicImage(
            @RequestAttribute Actor actor,
            @RequestPart("file") MultipartFile file) {
        var type = UploadType.validate(file, false);
        String key = cos.newPublicImageKey(type.extension());
        String url = cos.publicImageUrl(key)
                .orElseThrow(() -> new BizException(ErrorCode.OBJECT_STORAGE_UNAVAILABLE, "图片服务暂时不可用"));
        String fileName = type.displayName(file);
        try {
            cos.putPublicImage(key, type.contentType(), file.getSize(), () -> open(file));
            staff.record(actor, "主数据媒体", "上传公开图片", fileName, true);
            return new PublicImageResponse(key, url, fileName, type.contentType(), file.getSize());
        } catch (RuntimeException failure) {
            cos.discardPublicImage(key);
            throw failure;
        }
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
        var type = UploadType.validate(file, true);
        var owner = SupplierCertificateFiles.OWNER;
        var upload = new Upload(Bucket.PRIVATE, owner, Uploader.STAFF, actor.access().id(),
                type.displayName(file), type.contentType(), file.getSize());
        try (var stream = file.getInputStream()) {
            var meta = fileStorage.upload(upload, stream);
            try {
                String url = fileStorage.downloadUrl(owner, meta.id());
                staff.record(actor, "供应商管理", "上传资质证照", meta.originalName(), true);
                return new PrivateCertResponse(meta.id(), "file:" + meta.id(), meta.originalName(),
                        meta.mimeType(), meta.size(), url);
            } catch (RuntimeException failure) {
                try {
                    fileStorage.delete(owner, meta.id());
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        } catch (IOException e) {
            throw BizException.badRequest("读取文件失败，请重新选择");
        }
    }

    @Operation(summary = "签发供应商私桶证照的短期预览/下载地址")
    @GetMapping("/supplier-cert/{fileId}/url")
    @PreAuthorize("hasAuthority('suppliers')")
    public Map<String, String> signSupplierCertUrl(@RequestAttribute Actor actor, @PathVariable long fileId) {
        return Map.of("url", certificates.preview(actor, fileId));
    }

    @Operation(summary = "上传俱乐部营业执照（图片或 PDF）至私桶 COS")
    @PostMapping(path = "/club-license", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyAuthority('clubs.create','clubs.edit')")
    public PrivateCertResponse uploadClubLicense(
            @RequestAttribute Actor actor,
            @RequestPart("file") MultipartFile file) {
        var type = UploadType.validate(file, true);
        var upload = new Upload(Bucket.PRIVATE, ClubLicenseFiles.OWNER, Uploader.STAFF, actor.access().id(),
                type.displayName(file), type.contentType(), file.getSize());
        try (var stream = file.getInputStream()) {
            var meta = fileStorage.upload(upload, stream);
            try {
                String url = fileStorage.downloadUrl(ClubLicenseFiles.OWNER, meta.id());
                staff.record(actor, "俱乐部管理", "上传营业执照", meta.originalName(), true);
                return new PrivateCertResponse(meta.id(), "file:" + meta.id(), meta.originalName(),
                        meta.mimeType(), meta.size(), url);
            } catch (RuntimeException failure) {
                try {
                    fileStorage.delete(ClubLicenseFiles.OWNER, meta.id());
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        } catch (IOException e) {
            throw BizException.badRequest("读取文件失败，请重新选择");
        }
    }

    @Operation(summary = "签发俱乐部私桶营业执照的短期预览/下载地址")
    @GetMapping("/club-license/{fileId}/url")
    @PreAuthorize("hasAuthority('clubs')")
    public Map<String, String> signClubLicenseUrl(@RequestAttribute Actor actor, @PathVariable long fileId) {
        return Map.of("url", licenses.preview(actor, fileId));
    }

    private static InputStream open(MultipartFile file) {
        try {
            return file.getInputStream();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
