package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.aftersale.api.AfterSaleCases;
import com.rigour.mall.aftersale.api.AfterSaleCases.Event;
import com.rigour.mall.aftersale.api.AfterSaleCases.Evidence;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.foundation.IdGenerator;
import com.rigour.mall.identity.api.StaffPlatform;
import com.rigour.mall.usecase.aftersale.AfterSaleForms.Stage;
import com.rigour.mall.usecase.aftersale.AfterSaleQueries.Context;
import com.rigour.mall.usecase.aftersale.AfterSaleView.Entry;
import com.rigour.mall.usecase.media.UploadType;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AfterSaleFiles {
    private final FileStorage storage;
    private final AfterSaleCases cases;
    private final IdGenerator ids;
    private final StaffPlatform staff;

    AfterSaleFiles(
            FileStorage storage,
            AfterSaleCases cases,
            IdGenerator ids,
            StaffPlatform staff) {
        this.storage = storage;
        this.cases = cases;
        this.ids = ids;
        this.staff = staff;
    }

    static Owner owner(Stage stage, long target) {
        return new Owner("aftersale_" + stage.name().toLowerCase(java.util.Locale.ROOT), target);
    }

    long upload(AfterSaleAccess access, Stage stage, long target, MultipartFile file) {
        var type = UploadType.validate(file, false);
        var upload = new FileStorage.Upload(FileStorage.Bucket.PRIVATE, owner(stage, target),
                access.uploader(), access.id(), "photo." + type.extension(), type.contentType(), file.getSize());
        try (var input = file.getInputStream()) {
            return storage.upload(upload, input).id();
        } catch (IOException ex) {
            throw BizException.badRequest("图片无法读取，请重新上传");
        }
    }

    /** 事务内只核对本地元数据。唯一索引同时阻止同一张图跨申请重复使用。 */
    void bind(AfterSaleAccess access, String no, Stage stage, Long event, long target, List<Long> idsToBind) {
        for (long fileId : idsToBind) {
            var file = storage.metadata(owner(stage, target), fileId);
            if (file.bucket() != FileStorage.Bucket.PRIVATE || file.uploader() != access.uploader()
                    || file.uploaderId() != access.id()) {
                throw AfterSaleAccess.missing();
            }
            var proof = new Evidence(ids.nextId(), no, event, stage.name(), fileId, file.objectKey(), access.employee());
            if (cases.attach(proof) != 1) {
                throw BizException.stateConflict("图片绑定失败");
            }
        }
    }

    List<Entry> history(Context context) {
        var head = context.head();
        var access = context.access();
        var proofs = cases.files(head.no());
        var visible = context.items().stream().map(AfterSaleCases.Item::id).collect(Collectors.toSet());
        // 跨仓的整单附件可能涉及其他仓库。仅整单可见时展示，逐行事件按本仓裁剪。
        var events = cases.events(head.no()).stream().filter(e -> e.itemId() == null
                ? context.whole() : visible.contains(e.itemId())).toList();
        var operators = events.stream().map(Event::operator).filter(Objects::nonNull).collect(Collectors.toSet());
        if (head.creator() != null) {
            operators.add(head.creator());
        }
        Map<Long, String> names = access.mini() || operators.isEmpty() ? Map.of() : staff.displayNames(operators);
        var entries = new ArrayList<Entry>();
        if (context.whole()) {
            entries.add(new Entry("APPLY", null, operator(head.creator(), names), head.createdAt(),
                    head.description(), null, null, null, null, null,
                    photos(proofs, null, Stage.APPLY.name(), context.order().id())));
        }
        for (var event : events) {
            long target = event.itemId() == null ? head.id() : event.itemId();
            boolean internal = access.mini() && !"RETURN_SHIP".equals(event.stage());
            boolean rejection = "REVIEW".equals(event.stage()) && "REJECTED".equals(head.status());
            entries.add(new Entry(event.stage(), event.itemId(), operator(event.operator(), names), event.time(),
                    internal && !rejection ? null : event.remark(), event.quantity(), event.quality(),
                    event.mode(), event.carrier(), event.trackingNo(),
                    internal ? List.of() : photos(proofs, event.id(), event.stage(), target)));
        }
        return entries;
    }

    private static String operator(Long id, Map<Long, String> names) {
        return id == null ? "买家" : names.getOrDefault(id, "工作人员");
    }

    private List<String> photos(List<Evidence> proofs, Long eventId, String stage, long target) {
        var urls = new ArrayList<String>();
        for (var proof : proofs) {
            if (Objects.equals(eventId, proof.eventId()) && stage.equals(proof.stage())) {
                var owner = owner(Stage.valueOf(stage), target);
                var file = storage.metadata(owner, proof.fileId());
                if (file.bucket() == FileStorage.Bucket.PRIVATE && file.objectKey().equals(proof.key())) {
                    urls.add(storage.downloadUrl(owner, file.id()));
                }
            }
        }
        return urls;
    }
}
