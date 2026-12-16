package com.rigour.mall.integration.cos;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.IdGenerator;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 业务模块负责当前用户的授权，组件负责数据库归属、对象路径和 COS 操作。 */
@Service
final class CosFileStorage implements FileStorage {
    private static final Logger log = LoggerFactory.getLogger(CosFileStorage.class);
    private final CosRestObjectStorage cos;
    private final FileObjectMapper files;
    private final IdGenerator ids;

    CosFileStorage(CosRestObjectStorage cos, FileObjectMapper files, IdGenerator ids) {
        this.cos = cos;
        this.files = files;
        this.ids = ids;
    }

    @Override
    public Metadata upload(Upload upload, InputStream content) {
        requireOutsideTransaction();
        Objects.requireNonNull(content);
        long id = ids.nextId();
        String key = cos.newFileKey(upload);
        var digest = sha256();
        try {
            cos.putFile(upload.bucket(), key, upload.mimeType(), upload.size(), new DigestInputStream(content, digest));
            var file = new Metadata(id, upload.bucket(), key, upload.originalName(), upload.mimeType(), upload.size(),
                    HexFormat.of().formatHex(digest.digest()), upload.uploader(), upload.uploaderId(),
                    Instant.now().truncatedTo(ChronoUnit.MICROS));
            if (files.insert(upload.owner(), file) != 1) {
                throw BizException.stateConflict("保存文件记录失败");
            }
            return file;
        } catch (RuntimeException failure) {
            if (failure instanceof BizException biz && biz.errorCode() == ErrorCode.OBJECT_STORAGE_UNAVAILABLE) {
                throw failure;
            }
            // PUT 超时也可能已落桶，只补偿本次生成的唯一键，不删除业务方提交的路径。
            try {
                cos.deleteFile(upload.bucket(), key);
            } catch (RuntimeException compensation) {
                log.warn("文件上传补偿失败 fileId={} key={}", id, key);
                failure.addSuppressed(compensation);
            }
            throw failure;
        }
    }

    @Override
    public Metadata metadata(Owner owner, long fileId) {
        var row = find(owner, fileId);
        if (row.deleted()) {
            throw missing();
        }
        return metadata(owner, row);
    }

    @Override
    public List<Metadata> list(Owner owner) {
        return files.list(owner).stream().map(row -> metadata(owner, row)).toList();
    }

    @Override
    public Map<Owner, PublicFile> publicFiles(String domain, Map<Owner, Long> references) {
        if (references.isEmpty()) {
            return Map.of();
        }
        cos.requirePublicDomain(domain);
        Map<Owner, PublicFile> result = new HashMap<>();
        for (var row : files.references(domain, references.values())) {
            var owner = new Owner(domain, row.businessId());
            if (!Objects.equals(references.get(owner), row.id())) {
                continue;
            }
            try {
                if (cos.fileBucket(owner, row.objectKey()) == Bucket.PUBLIC) {
                    var file = new Metadata(row.id(), Bucket.PUBLIC, row.objectKey(), row.originalName(), row.mimeType(),
                            row.size(), row.sha256(), row.uploader(), row.uploaderId(), row.createdAt());
                    result.put(owner, new PublicFile(file, cos.fileUrl(Bucket.PUBLIC, row.objectKey())));
                }
            } catch (BizException ex) {
                // 历史路径不属于该业务域时只跳过这一项，基础设施异常不能伪装成文件缺失。
                if (ex.errorCode() != ErrorCode.NOT_FOUND) {
                    throw ex;
                }
            }
        }
        return result;
    }

    @Override
    public String downloadUrl(Owner owner, long fileId) {
        var file = metadata(owner, fileId);
        return cos.fileUrl(file.bucket(), file.objectKey());
    }

    @Override
    public void download(Owner owner, long fileId, OutputStream destination) {
        requireOutsideTransaction();
        Objects.requireNonNull(destination);
        var file = metadata(owner, fileId);
        cos.getFile(file.bucket(), file.objectKey(), destination);
    }

    @Override
    public void deletePublic(Owner owner, long fileId, String expectedKey) {
        requireOutsideTransaction();
        var row = find(owner, fileId);
        if (!row.deleted()) {
            var file = metadata(owner, row);
            if (file.bucket() != Bucket.PUBLIC || !file.objectKey().equals(expectedKey)) {
                throw missing();
            }
            remove(owner, file);
        }
    }

    @Override
    public void delete(Owner owner, long fileId) {
        requireOutsideTransaction();
        var row = find(owner, fileId);
        if (!row.deleted()) {
            remove(owner, metadata(owner, row));
        }
    }

    @Override
    public List<Long> deleteAll(Owner owner, Collection<Long> fileIds) {
        requireOutsideTransaction();
        if (fileIds.isEmpty()) {
            return List.of();
        }
        var unique = new LinkedHashSet<>(fileIds);
        var rows = files.find(owner, unique);
        if (rows.size() != unique.size()) {
            throw missing();
        }
        // 在第一次外呼前完成整批归属及路径校验，避免发现越权前已经删除部分文件。
        var active = rows.stream().filter(row -> !row.deleted()).map(row -> metadata(owner, row)).toList();
        var failed = new ArrayList<Long>();
        for (var file : active) {
            try {
                remove(owner, file);
            } catch (BizException | DataAccessException failure) {
                log.warn("批量文件删除需重试 fileId={} errorType={}", file.id(), failure.getClass().getSimpleName());
                failed.add(file.id());
            }
        }
        return List.copyOf(failed);
    }

    private void remove(Owner owner, Metadata file) {
        // 先删对象，再隐藏元数据。若数据库写入失败，重试时 COS 404 也视为成功。
        cos.deleteFile(file.bucket(), file.objectKey());
        files.markDeleted(owner, file.id());
    }

    private FileObjectMapper.Row find(Owner owner, long fileId) {
        var rows = files.find(owner, List.of(fileId));
        if (rows.isEmpty()) {
            throw missing();
        }
        return rows.getFirst();
    }

    private Metadata metadata(Owner owner, FileObjectMapper.Row row) {
        return new Metadata(row.id(), cos.fileBucket(owner, row.objectKey()), row.objectKey(), row.originalName(),
                row.mimeType(), row.size(), row.sha256(), row.uploader(), row.uploaderId(), row.createdAt());
    }

    private static void requireOutsideTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("请在数据库事务外执行文件传输");
        }
    }

    private static BizException missing() {
        return BizException.notFound("文件不存在或不属于当前业务");
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
