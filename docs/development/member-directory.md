# 商城用户档案与俱乐部关联

以 /api/admin/v1 为前缀。先执行 V202612152090 及 V202612152100，再发布 API 和管理端。V202612152100 只给浏览事件新增可空列，不回填历史时长。旧版本服务可忽略该列。

| 请求 | 约定 |
| --- | --- |
| GET identity/users | users 权限。支持 keyword、clubId、status、regStart、regEnd、page、size。注册日期按北京时间含首尾日，时间存储使用 UTC |
| GET identity/users/summary | 全局统计。近 30 天活跃以有浏览或有效订单为准 |
| GET identity/users/{id} 和 customer/clubs/{id} | 分别需要 users 或 clubs。可选 page 从 1 起，每个关联记录集合独立按 50 条取同一页，使用 user 或 club 上的总数翻页 |
| PUT identity/users/{id} | users 加 users.edit。提交 version、displayName、primaryClubId、remark。更改 status 须另有 users.status。不接受后台改核验手机号 |
| PUT identity/users/{id}/status | users 加 users.status，提交 version 和 status。用户状态从 user_status 字典取名 |
| GET identity/users/export | users 加 users.export。复用列表筛选，最多 5000 条，超限返回 400 并提示缩小范围 |
| GET trade/orders/{orderNo}/contract | 复用订单查看权限。只对存在有效合同的账期订单展示入口，签署文件由订单接口按权限返回 |

primaryClubId 是手动归属，置空恢复自动。clubId 为展示归属，手动优先，其次最近有效订单，再按已核验手机号匹配生效中的俱乐部采购身份。档案归属不授予采购权限。仅允许新选已启用俱乐部，保留原已停用归属直至改选。

已购包含已付款或已放行的现金单及应收已结清的账期单。已购金额合计订单应付金额。账期单含结清与未结清，不能把两组订单数相加。均排除取消、关闭及已删除订单。未付按未结应收逐单扣减调整和实收，下限为零。contractCount 与 hasContract 均排除已删除或作废合同。

浏览明细 durationSeconds 对应 operations_user_browse_event.duration_seconds。数据提供方应在单次访问结束后追加事件，browsed_at 为访问开始的 UTC 时间，时长只计算页面在前台的整秒数。未采集传空，零秒为有效值。后台刷新只重读商城数据，微信登录绑定和行为上报由小程序链路提供。
