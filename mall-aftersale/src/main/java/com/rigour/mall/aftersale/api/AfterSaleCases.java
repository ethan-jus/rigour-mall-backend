package com.rigour.mall.aftersale.api;

import java.util.List;

public interface AfterSaleCases {
    record Head(long id, String no, String orderNo, String userNo, String type, String source,
                String status, String reason, String description, long version, java.time.Instant createdAt,
                Long creator, String clubCode) {}

    record Item(long id, String no, String orderNo, String shipmentNo, String kind, long sourceId,
                String skuCode, Long receiptId, int applied, int approved, int received, String progress,
                String status, String type, String source, String reason, java.time.Instant createdAt, String trackingNo) {}

    record Event(long id, String no, String stage, Long operator, String remark, String mode,
                 String carrier, String trackingNo, Long itemId, Integer quantity, String quality,
                 java.time.Instant time) {}

    record Evidence(long id, String no, Long eventId, String stage, long fileId, String key, Long actor) {}

    /** 只查已授权订单，未申请返回空列表。 */
    List<Head> heads(String orderNo);

    /** 按限定的非空订单集合读取历史与在办明细，供核对数量和按配送裁剪。 */
    List<Item> items(List<String> orders);

    /** 返回单据事件，调用方负责按明细授权裁剪。 */
    List<Event> events(String no);

    /** 返回本次功能登记的文件元数据，未验证归属前不得签发。 */
    List<Evidence> files(String no);

    /** 以下写入要求同一事务内持有订单锁，返回影响行数，版本冲突返回零。 */
    int create(Head head);

    /** 新增已核验的申请明细，成功返回一。 */
    int addItem(Item item, Long actor);

    /** 按主单版本推进，退回运单不会被补发行覆盖。 */
    int advance(Head head, String status, String trackingNo, Long actor);

    /** 更新本行进度，成功返回一。 */
    int progress(Item item, int approved, int received, String progress, Long actor);

    /** 追加事实，成功返回一。 */
    int append(Event event);

    /** 记录事件关联的本次实收或补发量，成功返回一。 */
    int addResult(long id, Event event);

    /** 绑定不可重复使用的受控文件，成功返回一。 */
    int attach(Evidence file);
}
