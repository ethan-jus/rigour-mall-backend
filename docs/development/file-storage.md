# 后端文件存储接入

业务模块通过构造器注入 `com.rigour.mall.foundation.FileStorage`。`mall-application` 提供 COS 实现及 `sys_file_object` 的 MyBatis 映射。无需依赖其他业务模块，也无需在业务代码中拼接桶名、对象键或签名。组件供后端内部调用，未新增可凭文件 ID 直接操作的 HTTP 接口。

## 管理端图片和证照

商品与品类图片用 `master-media/public-image`，在售商品多图用 `catalog/listing-images`。上传后保存公开图片对象键。两种接口复用 `UploadType.validate(file, false)` 校验 JPEG、PNG、WebP 的类型、文件标记和大小。每个文件最多 8 MB，多图每批最多 10 张。代理按单文件 9m、多图 81m 预留表单开销。

供应商证照用 `master-media/supplier-cert`，允许额外上传 PDF。沿用私有文件域 `supplier_cert` 和历史归属 ID 1。页面保存 `file:<文件ID>`，预览时由 `SupplierCertificateFiles` 校验并签发临时地址。未绑定的附件仅上传者可预览及绑定。关联有效供应商后，具备供应商查看权限的员工可预览。其他业务接入私有附件时使用本业务的归属和权限。

## 按单据上传和读取

先校验调用者对单据的操作权限和数据范围。由业务代码指定可见性、业务域和已核实的单据 ID，从登录身份获取上传者。服务端应校验实际文件格式、大小和用途，避免直接采信客户端提供的 MIME 类型。合同、收据、付款凭证等使用 `PRIVATE`。

```java
import com.rigour.mall.foundation.FileStorage;
import com.rigour.mall.foundation.FileStorage.*;
import java.io.InputStream;

// 在用例中注入 FileStorage files。先校验订单权限和 PDF 内容。
var order = new Owner("order", orderId);
var request = new Upload(Bucket.PRIVATE, order, Uploader.STAFF, employeeId,
        originalName, "application/pdf", size);
Metadata receipt;
try (InputStream input = attachment.getInputStream()) {
    receipt = files.upload(request, input);
}
long fileId = receipt.id();

Metadata info = files.metadata(order, fileId);
var attachments = files.list(order);
String temporaryUrl = files.downloadUrl(order, fileId);

// 也可由后端直接把字节写入输出流，调用方负责关闭输出流。
files.download(order, fileId, outputStream);
```

在 HTTP 响应中按项目约定把长整型 ID 转为字符串。通用文件元数据由组件记录归属、文件 ID 和对象键。在售、订单、合同、售后和财务中的单文件业务引用使用一个 JSON 字段，保存 `file_key` 和 `url`，其中私有 URL 在库中为空串。签名地址按需生成，不入库、不缓存、不写日志。私有链接有效期为 5 分钟，持有者在有效期内可以读取文件。

```java
// 只上传确定可以公开展示的内容，无需事先登记模块。模块名进入目录，原始文件名不进入 URL。
var article = new Owner("support", articleId);
var banner = new Upload(Bucket.PUBLIC, article, Uploader.STAFF, employeeId,
        "帮助中心.png", "image/png", size);
try (var input = image.getInputStream()) {
    var file = files.upload(banner, input);
    String publicUrl = files.downloadUrl(article, file.id());
}
```

`Owner` 的业务域用固定小写英文标识，如 `order`、`finance`、`aftersale`、`support`，同一模块有不同单据类型时使用不同标识避免 ID 冲突。会员上传使用 `Uploader.CUSTOMER` 和已认证的会员 ID。下载、删除和查询均按业务域和单据 ID 限定范围。

## 删除与重试

```java
// 业务先确认附件可删、没有其他引用，并满足历史保留要求。
files.delete(order, fileId);
var retryIds = files.deleteAll(order, fileIds);
```

- 所有网络传输必须在数据库事务外执行。调用方需要关联业务记录时，先上传，再以短事务保存关联。关联失败且文件确认无其他引用时，按本次返回的 ID 补偿删除。
- 上传过程中计算 SHA-256，保存原始文件名、大小、MIME、单据和上传者。上传或元数据写入失败时尝试清理本次生成的对象。补偿失败需按后端日志中的文件 ID 核查。
- 删除先移除 COS 实物，再把 `sys_file_object.deleted` 置为 1，保留审计字段。重复删除同一单据已删除的文件成功，未归属当前单据的文件返回不存在。已被交易、财务或合同引用的文件由业务模块禁止删除。
- 批量删除先去重并检查整批归属，有越权或不存在的 ID 时整批拒绝。校验通过后逐个处理，只返回需要重试的 ID。不同单据分开调用。删除后列表和下载不再返回该文件。

## 环境与发布

部署时分别配置两个桶和各自前缀。新文件使用北京时间的 `yyyy/MM/dd` 目录。商品图日期紧跟公桶商品图前缀。通用文件日期放在业务域之下，如 `<私桶前缀>/order/2026/12/15/<UUID>.pdf`。未带日期的历史对象仍按原键校验归属并读取。

1. 在目标库按项目的 Flyway 流程执行 [V202612151900](../../mall-application/src/main/resources/db/migration/V202612151900__file_object_soft_delete.sql)。缺少 `deleted` 的库会补列，已存在时跳过。已有商品图无需移动。V202612151910 回填业务引用，核对新版本正常后再发布 V202612151920 移除旧键列。
2. 按[图片和附件配置](../architecture/在售商品接口实现.md#图片和附件)注入当前环境的受限凭据。公有文件用 `MALL_COS_PUBLIC_FILE_PREFIX`，商品图用 `MALL_COS_PUBLIC_KEY_PREFIX`，私有文件用 `MALL_COS_PRIVATE_KEY_PREFIX`。启用的桶必须显式注入配置。通用上传按 `Owner.domain` 自动分目录，无需逐个配置。订单、售后和财务文件均使用私桶。已有数据的环境切换前缀前须同步迁移对象和元数据。
3. 各环境的服务身份仅需对应父目录下对象的 `PutObject`、`GetObject` 和 `DeleteObject` 权限。开发公桶身份授权 `dev/public/*` 和原有的 `dev/catalog/listings/*`，开发私桶身份授权 `dev/mall/private/*`。生产身份单独授权对应的 `prod/` 路径，禁止跨环境。星号只用于权限策略，配置中的前缀不含星号和末尾斜杠。两个桶均保持私有 ACL。按桶策略单独授予公有桶中商品图和公开素材目录匿名 `GetObject`，不开放列举、写入、删除及私桶。公有目录未完成授权时，后端能正常下载，匿名直链仍会返回 403。
4. 发布后用临时文件验收。核对两类文件下载字节和 SHA-256，验证公开地址可直接打开、私有原始地址拒绝访问、签名地址可读、跨业务单据不可读删。最后删除测试文件并复查 COS 及业务列表。
