package com.rigour.mall.usecase.media;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.supply.api.SupplierDirectory.CertInput;
import com.rigour.mall.supply.api.SupplierDirectory.SupplierCertItem;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class SupplierCertificateFiles {
    // 兼容已有的证照文件域。保存之前的附件只能由本次上传人使用。
    public static final FileStorage.Owner OWNER = new FileStorage.Owner("supplier_cert", 1L);
    private final FileStorage files;
    private final CertificateLinkMapper links;

    public SupplierCertificateFiles(FileStorage files, CertificateLinkMapper links) {
        this.files = files;
        this.links = links;
    }

    public String preview(Actor actor, long fileId) {
        if (!links.attached("file:" + fileId)) requireUploader(actor, fileId);
        return files.downloadUrl(OWNER, fileId);
    }

    public void checkNewFiles(Actor actor, List<CertInput> requested, List<SupplierCertItem> saved) {
        if (requested == null) return;
        for (var cert : requested) {
            String key = cert.fileKey();
            if (key == null || key.isBlank() || saved.stream().anyMatch(c -> key.equals(c.fileKey()))) continue;
            if (!key.matches("file:[1-9][0-9]{0,18}")) throw BizException.badRequest("请重新上传证照附件");
            try {
                requireUploader(actor, Long.parseLong(key.substring(5)));
            } catch (NumberFormatException ex) {
                throw BizException.badRequest("证照附件无效，请重新上传");
            }
        }
    }

    private void requireUploader(Actor actor, long id) {
        var meta = files.metadata(OWNER, id);
        if (meta.uploader() != FileStorage.Uploader.STAFF || meta.uploaderId() != actor.access().id()) {
            throw BizException.notFound("附件不存在或没有访问权限");
        }
    }
}
