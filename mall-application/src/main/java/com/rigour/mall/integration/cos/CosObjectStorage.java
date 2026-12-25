package com.rigour.mall.integration.cos;

import com.rigour.mall.foundation.PublicImageUrls;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;

/** 在售公开图片和私有附件在商城应用层使用的 COS 边界。 */
public interface CosObjectStorage extends PublicImageUrls {
    /**
     * 为本次公开商品图片上传生成唯一对象键。
     *
     * @param extension 验证过的图片扩展名，省略点号
     * @return 配置的公开命名空间中的新对象键
     */
    String newPublicImageKey(String extension);

    /**
     * 校验货架提交的公开图片引用处于配置的命名空间。
     *
     * @param objectKey 货架提交的相对对象键
     */
    @Override
    void requirePublicImageReference(String objectKey);

    /**
     * 从受控公开桶的交付地址生成稳定的 unsigned 图片 URL。
     *
     * @param objectKey 图片表中的相对对象键
     * @return 链接。未启用 COS 或历史键不在公开命名空间时为空
     */
    @Override
    Optional<String> publicImageUrl(String objectKey);

    /**
     * 写入本次生成的公开对象键，使用已验证的内容格式及长度。
     *
     * @param objectKey 本次生成的公开对象键
     * @param contentType 验证后的图片 MIME 类型
     * @param sizeBytes 全部请求体的字节数
     * @param content 可重新打开图片流的提供方，由 HTTP 客户端关闭每次打开的流
     */
    void putPublicImage(String objectKey, String contentType, long sizeBytes, Supplier<InputStream> content);

    /**
     * 尝试补偿失败批次本次生成的公开对象键。补偿失败须记录追踪信息。
     *
     * @param objectKey 本次上传尝试生成的公开对象键
     */
    void discardPublicImage(String objectKey);

    /**
     * 为私有对象每次重新生成短时 GET 签名。
     * 调用者应先以业务记录和当前调用方完成数据归属及读取权限校验。
     *
     * @param objectKey 已获本次业务授权的相对私有对象键
     * @return 本次读取可用的临时 HTTPS 访问地址
     */
    String signPrivateGet(String objectKey);

    /** 仅限签约前已授权的私桶合同章。截止时间取服务端原报价，最长 15 分钟。 */
    String signQuoteSeal(String objectKey, Instant quoteExpiresAt);

    /** 只检查私桶和目录配置，不做网络探测。 */
    boolean privateFilesConfigured();

    /** 只接受已授权生效模板的私桶合同章键，在数据库事务外传输。 */
    void readContractSeal(String objectKey, OutputStream target);
}
