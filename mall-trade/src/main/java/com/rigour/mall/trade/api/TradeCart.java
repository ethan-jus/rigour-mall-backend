package com.rigour.mall.trade.api;

import java.util.List;

/** 购物车按本人编号及采购俱乐部编码隔离，个人采购使用空串。写入前应用层须锁定已核验会员。 */
public interface TradeCart {
    /** 返回指定主体的所有采购意向，写事务传入 lock 锁定待修改行，无记录返回空列表。 */
    List<CartLine> items(String userNo, String clubCode, boolean lock);

    /** 仅锁定本人和当前主体下指定规格的明细，无记录返回空值。 */
    CartLine lockSku(String userNo, String clubCode, String skuCode);

    /** 批量锁定本人和当前主体下的目标明细，调用方核对缺行与行版本。 */
    List<CartLine> lockItems(String userNo, String clubCode, List<Long> itemIds);

    /** 新增已校验的购买意向，返回写入行数，同一主体同规格不允许重复插入。 */
    int insert(String userNo, String clubCode, CartLine line);

    /** 按主键和旧版本更新同一主体的非空明细集合，影响行数不足时调用方必须回滚。 */
    int update(String userNo, String clubCode, List<CartLine> lines);

    /** 按主键和版本移除一行，仅在匹配当前主体和版本时返回 1。 */
    int remove(String userNo, String clubCode, long itemId, long version);

    /** 只清空当前采购主体的购买意向，返回实际移除行数，空单允许重复清空。 */
    int clear(String userNo, String clubCode);
}
