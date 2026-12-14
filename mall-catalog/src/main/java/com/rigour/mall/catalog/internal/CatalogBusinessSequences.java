package com.rigour.mall.catalog.internal;

import java.util.function.LongSupplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 按业务类型分配持久流水。数据库行锁保证多个应用实例不会领取重叠号段。 */
@Service
class CatalogBusinessSequences {
    /** 新建货架使用的流水编码。 */
    private static final String LISTING = "LISTING";

    /** 新建普通商品买赠使用的流水编码。 */
    private static final String PRODUCT_GIFT = "PRODUCT_GIFT";

    /** 商品业务流水的数据访问。 */
    private final CatalogBusinessSequenceMapper mapper;

    CatalogBusinessSequences(CatalogBusinessSequenceMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 用独立短事务一次领取货架号段，导入期间可以用该号段创建多条货架。
     *
     * @param actorId 领取号段的员工 ID。
     * @param count 号段包含的编号数。
     * @return 号段首个 13 位毫秒编号。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long reserveListings(long actorId, int count) {
        return reserve(LISTING, actorId, count, System::currentTimeMillis);
    }

    /**
     * 在普通规则创建事务中领取下一个规则号。
     *
     * @param actorId 新建规则的员工 ID。
     * @return 新规则的流水。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long nextPromotion(long actorId) {
        return reserve(PRODUCT_GIFT, actorId, 1, () -> 1L);
    }

    private long reserve(String sequenceCode, long actorId, int count, LongSupplier minimum) {
        if (count < 1) {
            throw new IllegalArgumentException("业务编号领取数量须大于 0");
        }
        long previous = mapper.lockLastAllocated(sequenceCode);
        long first = Math.max(minimum.getAsLong(), Math.incrementExact(previous));
        long last = Math.addExact(first, count - 1L);
        if (LISTING.equals(sequenceCode)) {
            CatalogBusinessCode.validateListingNumber(first);
            CatalogBusinessCode.validateListingNumber(last);
        }
        if (mapper.updateLastAllocated(sequenceCode, last, actorId) != 1) {
            throw new IllegalStateException("商品业务流水未更新");
        }
        return first;
    }
}
