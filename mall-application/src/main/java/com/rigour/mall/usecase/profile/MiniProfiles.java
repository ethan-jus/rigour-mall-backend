package com.rigour.mall.usecase.profile;

import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.identity.api.MemberProfiles;
import com.rigour.mall.identity.api.MemberProfiles.Profile;
import com.rigour.mall.usecase.media.UploadType;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class MiniProfiles {
    private static final Logger log = LoggerFactory.getLogger(MiniProfiles.class);
    private final MemberProfiles profiles;
    private final CheckoutCustomerReads customers;
    private final FileStorage files;
    private final TransactionTemplate transactions;

    MiniProfiles(MemberProfiles profiles, CheckoutCustomerReads customers, FileStorage files,
                 PlatformTransactionManager manager) {
        this.profiles = profiles;
        this.customers = customers;
        this.files = files;
        this.transactions = new TransactionTemplate(manager);
    }

    public MiniProfile get(long userId) {
        var p = profiles.get(userId, false);
        var club = club(p, false);
        var owner = new Owner("member-avatar", userId);
        var avatar = avatar(owner, p.avatarKey());
        return new MiniProfile(p.displayName(), avatar == null ? null : files.downloadUrl(owner, avatar.id()),
                p.verifiedPhone(), p.bio(), p.gender(), p.birthday(), p.province(), p.city(), p.district(),
                club == null ? null : Long.toString(club.clubId()), club == null ? null : club.clubName());
    }

    public void update(long userId, ProfileChanges changes) {
        transactions.executeWithoutResult(status -> {
            var current = profiles.get(userId, true);
            var next = changes.apply(current, LocalDate.now(ZoneId.of("Asia/Shanghai")));
            // 默认归属不授予采购权。保存时锁定有效角色，历史归属失效不阻止修改其他资料。
            if (changes.primaryClubId() != null && next.primaryClubId() != null && club(next, true) == null) {
                throw BizException.forbidden("只能选择本人有采购权限的俱乐部");
            }
            if (!next.equals(current)) {
                profiles.save(userId, next);
            }
        });
    }

    private CheckoutClub club(Profile p, boolean lock) {
        if (p.primaryClubId() == null || p.phoneVerifiedAt() == null || p.verifiedPhone() == null) {
            return null;
        }
        return customers.club(p.id(), p.verifiedPhone(), p.primaryClubId(), lock);
    }

    public String replaceAvatar(long userId, MultipartFile file) {
        var type = UploadType.validate(file, false);
        var owner = new Owner("member-avatar", userId);
        var upload = new FileStorage.Upload(FileStorage.Bucket.PRIVATE, owner, FileStorage.Uploader.CUSTOMER,
                userId, "avatar." + type.extension(), type.contentType(), file.getSize());
        Metadata uploaded;
        try (var input = file.getInputStream()) {
            uploaded = files.upload(upload, input);
        } catch (IOException failure) {
            throw BizException.badRequest("file", "头像读取失败，请重新上传");
        }

        // 事务内只切换引用。并发替换时仅回收自己替换掉的旧头像，不能清空整个会员目录。
        String url;
        String previous;
        var readyToCommit = new AtomicBoolean();
        try {
            url = files.downloadUrl(owner, uploaded.id());
            previous = transactions.execute(status -> {
                var current = profiles.get(userId, true);
                profiles.save(userId, current.withAvatar(uploaded.objectKey()));
                readyToCommit.set(true);
                return current.avatarKey();
            });
        } catch (RuntimeException failure) {
            // 回调完成后连接中断也可能已提交，不能仅凭异常类型判断是否可删。
            if (readyToCommit.get()) {
                log.warn("头像事务结果待核实 fileId={}", uploaded.id());
            } else {
                discard(owner, uploaded.objectKey());
            }
            throw failure;
        }
        discard(owner, previous);
        return url;
    }

    private Metadata avatar(Owner owner, String key) {
        if (key == null) {
            return null;
        }
        return files.list(owner).stream().filter(file -> file.objectKey().equals(key)).findFirst().orElse(null);
    }

    private void discard(Owner owner, String key) {
        if (key == null) {
            return;
        }
        try {
            var file = avatar(owner, key);
            if (file != null) {
                files.delete(owner, file.id());
            }
        } catch (RuntimeException failure) {
            log.warn("会员头像清理失败 ownerId={} errorType={}", owner.businessId(), failure.getClass().getSimpleName());
        }
    }
}
