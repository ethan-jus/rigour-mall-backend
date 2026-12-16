package com.rigour.mall.usecase.media;

import com.rigour.mall.customer.api.ClubDirectory.AttachmentInput;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.identity.api.StaffPlatform.Actor;
import com.rigour.mall.integration.cos.CosObjectStorage;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ClubLicenseFiles {
    public static final FileStorage.Owner OWNER = new FileStorage.Owner("club_license", 1L);
    private final FileStorage files;
    private final CertificateLinkMapper links;
    private final CosObjectStorage images;

    ClubLicenseFiles(FileStorage files, CertificateLinkMapper links, CosObjectStorage images) {
        this.files = files;
        this.links = links;
        this.images = images;
    }

    public String preview(Actor actor, long id) {
        if (!links.clubLicense("file:" + id, null)) requireUploader(actor, id);
        return files.downloadUrl(OWNER, id);
    }

    public void check(Actor actor, Long clubId, List<AttachmentInput> rows) {
        if (rows == null) return;
        boolean license = false;
        for (var row : rows) {
            String key = row.fileKey();
            if (key == null || key.isBlank()) throw BizException.badRequest("请先上传附件");
            if ("PHOTO".equals(row.category())) {
                if (images.publicImageUrl(key).isEmpty()) throw BizException.badRequest("门店照片无效，请重新上传");
                continue;
            }
            if (license || !"LICENSE".equals(row.category()) || !key.matches("file:[1-9][0-9]{0,18}")) {
                throw BizException.badRequest("仅支持一份营业执照和最多五张门店照片");
            }
            license = true;
            if (clubId != null && links.clubLicense(key, clubId)) continue;
            try {
                requireUploader(actor, Long.parseLong(key.substring(5)));
            } catch (NumberFormatException e) {
                throw BizException.badRequest("营业执照无效，请重新上传");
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
