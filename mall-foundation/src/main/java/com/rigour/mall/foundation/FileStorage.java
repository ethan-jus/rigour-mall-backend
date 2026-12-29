package com.rigour.mall.foundation;

import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 商城受控文件。业务模块先校验当前用户对单据的权限，再传入服务端确认的归属。
 * 文件操作应在数据库事务外执行。业务表持久化文件 ID，不保存签名地址。
 */
public interface FileStorage {
    enum Bucket { PUBLIC, PRIVATE }

    enum Uploader { STAFF, CUSTOMER }

    /** 业务域使用固定小写标识，同一单据的不同附件可通过文件 ID 区分。 */
    record Owner(String domain, long businessId) {
        public Owner {
            requireDomain(domain);
            if (businessId <= 0) {
                throw BizException.badRequest("文件归属无效");
            }
        }

        public static void requireDomain(String domain) {
            if (domain == null || !domain.matches("[a-z][a-z0-9_-]{0,47}")) {
                throw BizException.badRequest("文件归属无效");
            }
        }
    }

    /** 文件类型应由业务端检查内容后提供。对象键只保留安全扩展名。 */
    record Upload(Bucket bucket, Owner owner, Uploader uploader, long uploaderId,
                  String originalName, String mimeType, long size) {
        private static final Pattern MIME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.+_-]*/[A-Za-z0-9][A-Za-z0-9.+_-]*");

        public Upload {
            if (bucket == null || owner == null || uploader == null || uploaderId <= 0) {
                throw BizException.badRequest("请指定文件类型、归属及上传者");
            }
            if (originalName == null || originalName.isBlank() || originalName.length() > 200
                    || originalName.contains("/") || originalName.contains("\\")
                    || originalName.chars().anyMatch(Character::isISOControl)) {
                throw BizException.badRequest("文件名无效");
            }
            if (size <= 0 || mimeType == null || mimeType.length() > 100 || !MIME.matcher(mimeType).matches()) {
                throw BizException.badRequest("文件大小或 MIME 类型无效");
            }
        }
    }

    /** 元数据不含文件内容、签名或访问凭据。 */
    record Metadata(long id, Bucket bucket, String objectKey, String originalName, String mimeType,
                    long size, String sha256, Uploader uploader, long uploaderId, Instant createdAt) {}

    /** 上传一个文件并记录归属及摘要。调用者用 try-with-resources 管理输入流。 */
    Metadata upload(Upload upload, InputStream content);

    /** 查询当前单据下未删除的文件。 */
    Metadata metadata(Owner owner, long fileId);

    /** 按上传时间和文件 ID 排序，排除已删除文件。 */
    List<Metadata> list(Owner owner);

    record PublicFile(Metadata metadata, String url) {}

    /**
     * 批量核对同域的一单一文件引用，返回已授权公开的文件和稳定地址，不生成私有签名。
     * 缺失、已删、非公桶或归属不匹配的引用不返回，存储配置错误仍上抛。
     */
    Map<Owner, PublicFile> publicFiles(String domain, Map<Owner, Long> references);

    /** 公有文件返回稳定地址，私有文件返回本次授权的短期地址。 */
    String downloadUrl(Owner owner, long fileId);

    /** 流式下载，调用者管理输出流。 */
    void download(Owner owner, long fileId, OutputStream destination);

    /** 清理已退役的公桶图片。重复删除成功，归属、桶或键不匹配时拒绝，交由调用方核查。 */
    void deletePublic(Owner owner, long fileId, String expectedKey);

    /** 重复删除同一归属下已删除的文件视为成功。 */
    void delete(Owner owner, long fileId);

    /** 先校验整批归属，去重后逐个删除。只返回需要重试的文件 ID。 */
    List<Long> deleteAll(Owner owner, Collection<Long> fileIds);
}
