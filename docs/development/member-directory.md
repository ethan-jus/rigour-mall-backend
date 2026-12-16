# 商城用户档案与俱乐部关联

以 /api/admin/v1 为前缀。先执行 V202612152090 及 V202612152100，再发布 API 和管理端。V202612152100 只给浏览事件新增可空列，不回填历史时长。旧版本服务可忽略该列。

| 请求 | 约定 |
| --- | --- |
| GET identity/users | users 权限。支持 keyword、clubId、status、regStart、regEnd、page、size。注册日期按北京时间含首尾日，时间存储使用 UTC |
| GET identity/users/summary | 全局统计。近 30 天活跃以有浏览或有效订单为准 |
| GET identity/users/{id} 和 customer/clubs/{id} | 分别需要 users 或 clubs。可选 page 从 1 起，每个关联记录集合独立按 50 条取同一页，使用 user 或 club 上的总数翻页 |
| PUT identity/users/{id} | users 加 users.edit。提交 version、displayName、primaryClubId、remark。更改 status 须另有 users.status。备注可空，最多 500 字。手机号可未绑定，后台不能直接绑定或换号 |
| PUT identity/users/{id}/status | users 加 users.status，提交 version 和 status。用户状态从 user_status 字典取名 |
| GET identity/users/export | users 加 users.export。复用列表筛选，默认 CSV，可指定 format=xlsx。两种格式复用相同字段，最多 5000 条，超限返回 400 并提示缩小范围 |
| POST customer/clubs | clubs 加 clubs.create。按下方建档规则校验 |
| PUT customer/clubs/{id} | clubs 加 clubs.edit。须提交 version 和完整建档必填项。变更状态另需 clubs.status |
| GET trade/orders/{orderNo}/contract | 复用订单查看权限。只对存在有效合同的账期订单展示入口，签署文件由订单接口按权限返回 |

primaryClubId 是手动归属，置空恢复自动。clubId 为展示归属，手动优先，其次最近有效订单，再按已核验手机号匹配生效中的俱乐部采购身份。档案归属不授予采购权限。仅允许新选已启用俱乐部，保留原已停用归属直至改选。

已购包含已付款或已放行的现金单及应收已结清的账期单。已购金额合计订单应付金额。账期单含结清与未结清，不能把两组订单数相加。均排除取消、关闭及已删除订单。未付按未结应收逐单扣减调整和实收，下限为零。contractCount 与 hasContract 均排除已删除或作废合同。

浏览明细 durationSeconds 对应 operations_user_browse_event.duration_seconds。数据提供方应在单次访问结束后追加事件，browsed_at 为访问开始的 UTC 时间，时长只计算页面在前台的整秒数。未采集传空，零秒为有效值。后台刷新只重读商城数据，微信登录绑定和行为上报由小程序链路提供。

## 俱乐部建档规则

新增和编辑均须提供 name、ownerName、ownerPhone、provinceCode、cityCode、districtCode 和 detailAddress。省、市、区县须为启用且逐级隶属的区划。历史缺项不回填，编辑保存时补齐，独立启停接口不要求补录。

新增省略 levelCode 时默认 NORMAL（0 级）。managers 可不填，每位店长须同时提供 memberName 和 memberPhone。负责人和店长手机号须为 11 位有效格式，同一俱乐部内不得重复。编辑省略 managers 时保留店长，传空数组表示移除全部店长。采购身份变更前须核对手机号。

attachments 可选，营业执照 LICENSE 最多一份，门店照片 PHOTO 最多五张。编辑省略 attachments 时保留已有附件。

## 列表与批量操作

两种列表均按字面匹配关键词，页码从 1 开始，页大小 1 至 100。俱乐部支持 keyword、levelCode、ordered、cityCode、status。ordered 判断近 12 个月创建且符合已购口径的订单。关键词匹配名称、编号、有效负责人或店长的姓名与电话。

俱乐部复用[主档导入导出](import-export.md)，前缀为 `/api/admin/v1/master-data/clubs`。模板及导入要求 clubs、clubs.create、clubs.import，导出要求 clubs、clubs.export，均为全部范围。当前项目未登记俱乐部导入导出专项权限，按钮隐藏，接口拒绝未授权访问。

批量仅新增启用档案。除建档必填项外，要求填写唯一俱乐部编码。等级默认 NORMAL，每行支持一位可选店长，不支持批量附件。已有编码报错，整批回滚。导出负责人手机号脱敏，清单与导入模板分开。
