package com.rigour.mall.usecase.supply;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.supply.api.EvidenceStore;
import com.rigour.mall.supply.api.WarehouseFulfillment.ProofTarget;
import com.rigour.mall.supply.api.WarehouseFulfillment.ReceiptResult;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 仓管临时凭证仍按仓库权限访问。交易归档使用私桶键，网络写入不占用订单和仓库锁。 */
@Service
class CustomerAcceptanceFiles {
    private static final Logger LOG = LoggerFactory.getLogger(CustomerAcceptanceFiles.class);
    private final EvidenceStore evidence;
    private final FileStorage storage;
    private final TransactionTemplate transaction;

    CustomerAcceptanceFiles(EvidenceStore evidence, FileStorage storage, PlatformTransactionManager manager) {
        this.evidence = evidence;
        this.storage = storage;
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    String submit(ProofTarget target, long actor, List<String> keys, Function<List<String>, ReceiptResult> record) {
        var owner = new Owner("acceptance", target.shipmentId());
        var uploaded = new ArrayList<Metadata>();
        var retain = new AtomicBoolean();
        try {
            if (!target.registered()) {
                copyTemporary(owner, actor, keys, uploaded);
            }
            var objects = uploaded.stream().map(Metadata::objectKey).toList();
            var result = transaction.execute(status -> {
                var outcome = record.apply(objects);
                // 在提交前标记。提交结果不明时不能删除可能已被交易引用的凭证。
                retain.set(!outcome.replay());
                return outcome;
            });
            return result.receipt().acceptanceNo();
        } catch (RuntimeException ex) {
            if (retain.get()) {
                LOG.warn("签收事务结果需核对，配送 ID={}，文件 ID={}", owner.businessId(), ids(uploaded));
            }
            throw ex;
        } finally {
            if (!retain.get() && !uploaded.isEmpty()) {
                discard(owner, ids(uploaded));
            }
        }
    }

    private void copyTemporary(Owner owner, long actor, List<String> keys, List<Metadata> uploaded) {
        for (String key : keys) {
            EvidenceStore.Photo photo;
            try {
                // 不传任何已绑定单据的读取范围，只允许本人的有效临时图。
                photo = evidence.read(actor, key, Set.of(), Set.of(), Set.of());
            } catch (BizException ex) {
                if (ex.errorCode() != ErrorCode.NOT_FOUND) {
                    throw ex;
                }
                // 并发重试可能刚被另一请求绑定，交给锁内幂等判断。首次提交缺图一定失败。
                return;
            }
            String name = "image/png".equals(photo.mimeType()) ? "凭证.png" : "凭证.jpg";
            var upload = new FileStorage.Upload(FileStorage.Bucket.PRIVATE, owner, FileStorage.Uploader.STAFF,
                    actor, name, photo.mimeType(), photo.content().length);
            uploaded.add(storage.upload(upload, new ByteArrayInputStream(photo.content())));
        }
    }

    private static List<Long> ids(List<Metadata> files) {
        return files.stream().map(Metadata::id).toList();
    }

    private void discard(Owner owner, List<Long> ids) {
        try {
            var failed = storage.deleteAll(owner, ids);
            if (!failed.isEmpty()) {
                LOG.warn("签收凭证补偿需重试，配送 ID={}，文件 ID={}", owner.businessId(), failed);
            }
        } catch (RuntimeException ex) {
            LOG.warn("签收凭证补偿失败，配送 ID={}，文件 ID={}", owner.businessId(), ids, ex);
        }
    }
}
