package com.rigour.mall.foundation;

import java.security.SecureRandom;

/**
 * 线程安全的 63 位有序正整数雪花 ID 生成器，专用于全库 BIGINT UNSIGNED 主键。
 * 结构：0 (1位) | 毫秒时间戳差值 (41位) | 节点号 (10位) | 毫秒内序列号 (12位)。
 */
public final class IdGenerator {
    // 2026-01-01T00:00:00Z 纪元起点，保证 69 年内为正数且有序递增
    private static final long EPOCH_MILLIS = 1767225600000L;
    private static final long NODE_BITS = 10L;
    private static final long SEQUENCE_BITS = 12L;
    private static final long MAX_NODE_ID = (1L << NODE_BITS) - 1L;
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1L;
    private static final long NODE_SHIFT = SEQUENCE_BITS;
    private static final long TIMESTAMP_SHIFT = SEQUENCE_BITS + NODE_BITS;

    private final long nodeId;
    private long lastTimestamp = -1L;
    private long sequence = 0L;

    public IdGenerator(long nodeId) {
        if (nodeId < 0 || nodeId > MAX_NODE_ID) {
            throw new IllegalArgumentException("nodeId must be between 0 and " + MAX_NODE_ID);
        }
        this.nodeId = nodeId;
    }

    /**
     * 缺省构造：在未显式配置节点号时使用随机节点位，降低多实例碰撞概率。
     */
    public static IdGenerator randomNode() {
        return new IdGenerator(new SecureRandom().nextInt((int) MAX_NODE_ID + 1));
    }

    public synchronized long nextId() {
        long current = System.currentTimeMillis();
        if (current < this.lastTimestamp) {
            long drift = this.lastTimestamp - current;
            if (drift <= 50L) {
                current = waitUntil(this.lastTimestamp);
            } else {
                throw new IllegalStateException("System clock moved backwards by " + drift + "ms");
            }
        }
        if (current == this.lastTimestamp) {
            this.sequence = (this.sequence + 1L) & SEQUENCE_MASK;
            if (this.sequence == 0L) {
                current = waitUntil(this.lastTimestamp + 1L);
            }
        } else {
            this.sequence = 0L;
        }
        this.lastTimestamp = current;
        return ((current - EPOCH_MILLIS) << TIMESTAMP_SHIFT)
                | (this.nodeId << NODE_SHIFT)
                | this.sequence;
    }

    private long waitUntil(long targetMillis) {
        long now = System.currentTimeMillis();
        while (now < targetMillis) {
            Thread.onSpinWait();
            now = System.currentTimeMillis();
        }
        return now;
    }
}
