# 主档字段与公共字典

系统管理 → 数据字典（/system/dictionaries）通过菜单权限 dictionaries 进入。新增、编辑、启停分别授权 dictionaries.create、dictionaries.edit、dictionaries.status。涉及订单的字典另需订单全局数据范围。普通角色按需授权。

## 接口

基地址为 `/api/admin/v1/system/dicts`。使用后台登录凭据，写请求附幂等键。

| 方法和路径 | 用途 |
| --- | --- |
| GET ?codes=supplier_type,settlement_mode | 获取可选项。传 history=true 同时返回已停用项，仅供历史回显 |
| GET /manage | 获取可管理的字典及明细、流程限制与编码长度 |
| POST /manage、PUT /manage/{id} | 维护类型，字段为 code、name、remark、enabled |
| POST /manage/{groupId}/items、PUT /manage/{groupId}/items/{id} | 维护字典项，字段为 code、label、sortOrder、enabled，结算方式额外传 days |

编辑和启停携带读取时的 version，冲突后重新加载。编码创建后固定。停用保留历史值，禁止新引用。修改显示名称会影响历史展示，含义变化应新增编码并停用旧项。涉及流程判断的状态只能改名和排序。新增自定义字典后，业务页面按编码接入查询和校验。

## 供应商、商品和品类

- 供应商全称必填。合作中要求简称、18 位字母数字信用代码和至少一条有效报价。启用状态由合作状态决定。联系人、银行和资质按行校验。
- 类型、等级、行业、来源、联系人类型、证照类型、结算方式、开票类型、税率、交付方式按字典校验。账期在选择时取字典值，编辑原记录时保留原约定。品类、商品、报价单位取业务档案。
- 新增和变更报价按北京时间校验到期日。未改动的历史长期报价保留。报价的业务有效性由商品、规格、单位、启用状态和起止日期决定。
- 品类名称必填。商品名称、已启用并发布的品类、主单位及规格必填。主辅单位、销售方式、税率读取字典，辅助单位存在时校验换算比例。
- 变更字段时同步核对表单、保存与启停、导入模板、导出和历史数据。回归用例见 MasterDataWorkflowTest 及前端 tests/master-fields.test.mjs。
