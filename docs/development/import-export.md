# 管理端导入导出接入指南

已有主档新增一列，改对应的字段声明和取值或保存映射即可。新业务还要明确查询范围、写入规则和授权。可参考 [品类](../../mall-application/src/main/java/com/rigour/mall/web/admin/masterdata/CategoryWorkbookController.java) 和 [俱乐部](../../mall-application/src/main/java/com/rigour/mall/web/admin/masterdata/ClubWorkbookController.java)。

## 字段与复用边界

- `mall-foundation` 的 `foundation.tabular` 封装列声明、按名称取值、必填校验、分页写出和压缩包检查。只导出显式选择的字段，禁止反射遍历整个对象。POI 集中在应用层，业务模块无需新增依赖。
- 全局主档在 `web.admin.masterdata` 继承 `MasterWorkbookController<T, F>`，用固定的 `@RequestMapping` 声明路由。父类统一验权、模板、解析和响应。子类通过 `page`、`exportColumns`、`importer` 分别复用列表查询、定义导出列、调用领域新增接口。每个请求单独构建字典映射，避免在单例中保存操作人和筛选条件。
- 只读导出或有部门、仓库范围的业务直接组合使用 `ExportColumns` 和 `ExcelExport`，沿用原接口的权限、数据范围、限额和审计。02 用户管理传 `format=xlsx` 时按列表顺序导出 11 个业务字段，不含序号、用户编号、状态、注册时间和操作。省略格式时仍用 `CsvExport.encode` 输出旧版 14 列 CSV。不要为了共享导出而开放导入路由。

以下示例展示品类字段声明，具体构造参数见上面的品类实现。

```java
// 构造器中声明导入列。末尾 * 表示必填，读取时不带 *。
super("categories", "CATEGORY",
        List.of("品类名称*", "品类简称", "品类别名", "品类描述"), imports, staff);

// importer 中按列名读取，传给领域的创建命令。
String name = row.get("品类名称");

// exportColumns 中声明允许导出的列，顺序即文件列序。
return new ExportColumns<CategoryItem>(List.of(
        column("品类编码", CategoryItem::code),
        column("品类名称", CategoryItem::name),
        column("已发布", c -> c.published() ? "是" : "否")));
```

## 请求与事务

前缀为 `/api/admin/v1/master-data/{module}`，已接入 suppliers、categories、products、clubs。路由和操作范围由服务端确定。

| 请求 | 全部数据范围的必要授权 | 约定 |
| --- | --- | --- |
| GET /template | 页面、.create、.import | 下载空白 Excel，首行保留原列序和星号 |
| POST /import | 页面、.create、.import | multipart 字段 file，成功返回 created 数量 |
| GET /export | 页面、.export | 沿用列表生效筛选，不传页码。每次查询 100 条，最多 5 万条 |

1. 模板和输出为 XLSX。用 Apache POI 的 SXSSFWorkbook 写文本，XSSFWorkbook 读取。单表导入最多 500 行数据，文件不超过 2 MiB，解压不超过 16 MiB。空行跳过，公式、错误值和多余数据列报错。编码、电话、信用代码请按文本填写，超过 15 位的数值会拒绝，已经丢失的前导零无法推断。
2. 解析在事务外。每个业务独立使用稳定的业务类型。WorkbookImports 在同一事务中登记 sys_import_job、调用领域新增和写成功审计。任一行失败整批回滚，业务错误返回原始行号。保存回调须参与当前事务，不得另开独立事务或调用外部写接口。
3. 任务号由业务类型和文件内容的 SHA-256 摘要派生，唯一约束拦截并发重放。source_file_key 存储带 sha256 前缀的指纹，不保留原文件，不能用作对象下载地址。相同类型、相同字节再次提交返回 409。另存文件后字节可能改变，业务唯一性仍由领域校验和数据库保证。
4. 查询必须有稳定排序和唯一键兜底。导出发现总数改变或中途缺页时返回 409，超限返回 400。查询和网络写出不包大事务，成功写出后记录审计。分页不提供跨页时间点快照。

### 03 俱乐部

- V202612171518 登记 clubs.import、clubs.export，普通角色按需分配。模板和导入同时要求 clubs.create。
- 使用俱乐部专用模板，负责人和店长各填一组有效的姓名与手机号，省市区按编码填写。支持 XLSX、XLS 和 UTF-8 CSV，单文件 2 MiB、500 行以内。仅新增，按俱乐部编码忽略大小写，跳过已建档、已删除和文件内重复的编码。全部跳过返回 created 为 0。已有档案及采购身份保持原样。
- 列表按当前筛选导出 12 个业务字段，不含序号、操作、编号和状态，省市合并，负责人电话脱敏。

### 04 供应商

- 下载模板与导入要求全局 suppliers、suppliers.create、suppliers.import。支持 XLSX、XLS 和 UTF-8 CSV，最多 500 行、2 MiB。模板依次为供应商全称、供应商简称、统一社会信用代码、注册地址，前三列必填。使用 18 位字母数字信用代码匹配未删除的供应商，忽略大小写。
- POST /import 的查询参数为 mode 和 duplicate。CREATE 配 SKIP 时同一文件保留首行，跳过已有档案。UPSERT 配 OVERWRITE 还要求全局 suppliers.edit，同一文件取最后一行。库内同一代码匹配多家时拒绝覆盖。新档案停止合作、停用。已有档案只更新全称、简称及非空注册地址，检查原版本，不覆盖启用标记、合作状态、报价、联系人、账户及证照。
- 带参数时返回 created、updated、skipped。省略两者时只新增并跳过重复，兼容返回 created。相同文件的覆盖和新增分别防重。导出按已生效的筛选条件和原型导出顺序生成，不导出信用代码、银行及证照信息。

### 05 品类和 06 商品

- 模板保留建档所需的输入列。导入支持 XLSX、XLS、UTF-8 CSV，单次最多 500 行、2 MiB。传 `mode=CREATE` 和 `duplicate=SKIP` 返回 `created`、`skipped`。旧调用不传两项时只返回 `created`。不开放覆盖。
- 品类按名称判重。商品填写 SKU 编码时按编码判重，未填时按已发布品类编码、商品名称和规格组合判重。已占用的 SKU 编码不能重用。同一文件保留首次出现的记录。全部重复返回新增 0 条。剩余记录在同一事务内新增为草稿。
- 导出使用当前查询条件，按 1207 原型的导出字段顺序输出。商品库存只汇总当前操作人有权查看的仓库，无访问范围时留空，有权限且为零时写 0。

## 管理端与回归

品类和商品用 `src/components/MasterBatch.vue` 选择文件，`src/api/catalogImport.ts` 提交导入，`src/api/workbook.ts` 下载模板和导出当前查询结果。

```vue
<MasterBatch v-if="dialogMode === 'import' && canImport" module="categories" title="品类管理"
  @close="closeDialog" @imported="closeDialog(); reset()" />
```

回归覆盖无权访问、模板往返、必填、长编码、脱敏、重复提交、行号、整批回滚、筛选一致性、空列表和上限。后端参考 WorkbookControllerTest、WorkbookImportsTest、MasterDataWorkflowTest、MemberDirectoryWorkflowTest，前端参考 tests/workbook.test.mjs。
