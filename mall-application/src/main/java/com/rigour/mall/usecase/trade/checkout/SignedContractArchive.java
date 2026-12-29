package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.ContractNumber;
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.Metadata;
import com.rigour.mall.foundation.FileStorage.Owner;
import com.rigour.mall.integration.cos.CosObjectStorage;
import com.rigour.mall.trade.api.TradeError;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 买家与报价校验后、下单事务前归档。企业章只能取自本次已生效的模板版本。 */
@Service
public class SignedContractArchive {
    private static final Logger LOG = LoggerFactory.getLogger(SignedContractArchive.class);
    private static final int MAX_SEAL_BYTES = 8 * 1024 * 1024;
    private final FileStorage files;
    private final CosObjectStorage objects;

    SignedContractArchive(FileStorage files, CosObjectStorage objects) {
        this.files = files;
        this.objects = objects;
    }

    /** 本地配置检查，不代表云端此刻可写。任一实际写入失败均阻断本次签署。 */
    public boolean ready() {
        return objects.privateFilesConfigured() && SignedContractPdf.available();
    }

    public ArchivedSignature store(String contractNo, String title, String content, long buyerId, String signerUserNo,
                                   Instant signedAt, String signaturePngBase64, String sealFileKey) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("签署文件必须在数据库事务外归档");
        }
        if (!ready()) {
            throw TradeError.CONTRACT_ARCHIVE_UNAVAILABLE.exception();
        }
        var owner = owner(contractNo);
        var signature = ContractImages.signature(signaturePngBase64);
        var seal = sealFileKey == null ? null : ContractImages.seal(readSeal(sealFileKey));
        var pdf = SignedContractPdf.create(contractNo, title, content, signerUserNo, signedAt, signature.image(), seal);
        var png = upload(owner, buyerId, "signature.png", "image/png", signature.png());
        try {
            var document = upload(owner, buyerId, "contract.pdf", "application/pdf", pdf);
            return new ArchivedSignature(png.objectKey(), document.objectKey(), png.sha256(), document.sha256());
        } catch (RuntimeException failure) {
            remove(owner, png.id());
            throw failure;
        }
    }

    /** 只允许展示归属本订单、由客户归档、与签署快照摘要相同的私桶手签图片。 */
    public boolean hasSignature(long orderId, String contractNo, String key, String digest) {
        return hasSignature(orderId, contractNo, key, digest, null);
    }

    /** 会员单独查看手签必须同时匹配归档时的上传人，不能凭门店代查权限读取。 */
    public boolean hasSignature(long orderId, String contractNo, String key, String digest, Long buyerId) {
        if (key == null || key.isBlank() || digest == null || digest.isBlank()
                || !ContractNumber.fromOrderId(orderId).equals(contractNo)) return false;
        return files.list(owner(contractNo)).stream().anyMatch(file ->
                file.bucket() == FileStorage.Bucket.PRIVATE && file.uploader() == FileStorage.Uploader.CUSTOMER
                        && (buyerId == null || buyerId.equals(file.uploaderId()))
                        && key.equals(file.objectKey()) && "image/png".equals(file.mimeType())
                        && digest.equalsIgnoreCase(file.sha256()));
    }

    /** 只清理已确认未引用的本次文件，并发请求共用合同编号时不能按编号整批删除。 */
    public void discard(String contractNo, ArchivedSignature archived) {
        var owner = owner(contractNo);
        try {
            for (var file : files.list(owner)) {
                if (file.bucket() == FileStorage.Bucket.PRIVATE
                        && (file.objectKey().equals(archived.signatureFileKey())
                        || file.objectKey().equals(archived.documentFileKey()))) {
                    remove(owner, file.id());
                }
            }
        } catch (RuntimeException failure) {
            LOG.warn("签署附件清理需复核 合同编号={}", contractNo);
        }
    }

    private void remove(Owner owner, long id) {
        try {
            files.delete(owner, id);
        } catch (RuntimeException failure) {
            LOG.warn("签署附件清理需复核 文件编号={}", id);
        }
    }

    private static Owner owner(String contractNo) {
        // 预签时已分配唯一 HT 编号，不要求存在订单。与管理端模板印章目录分离。
        return new Owner("contract_signed", ContractNumber.orderId(contractNo));
    }

    private Metadata upload(Owner owner, long buyerId, String name, String mime, byte[] bytes) {
        var request = new FileStorage.Upload(FileStorage.Bucket.PRIVATE, owner, FileStorage.Uploader.CUSTOMER,
                buyerId, name, mime, bytes.length);
        return files.upload(request, new ByteArrayInputStream(bytes));
    }

    private byte[] readSeal(String key) {
        // 即使存量对象大小异常也不允许无限制读取。不能因电子章缺失而生成无章的合同。
        var output = new ByteArrayOutputStream() {
            @Override
            public void write(byte[] bytes, int offset, int length) {
                if (length > MAX_SEAL_BYTES - size()) {
                    throw TradeError.SEAL_TOO_LARGE.exception();
                }
                super.write(bytes, offset, length);
            }

            @Override
            public void write(int value) {
                if (size() >= MAX_SEAL_BYTES) {
                    throw TradeError.SEAL_TOO_LARGE.exception();
                }
                super.write(value);
            }
        };
        objects.readContractSeal(key, output);
        return output.toByteArray();
    }
}
