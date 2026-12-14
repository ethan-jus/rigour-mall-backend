package com.rigour.mall.catalog.api.dto;

/**
 * 商品域写操作的业务结果及幂等重放信息。
 *
 * @param <T> 调用方实际接收的业务结果类型。
 * @param result 本次成功操作或该幂等键首次成功操作的返回值。
 * @param replayed 是否重放已保存的成功结果，重放时不重复写货架或审计。
 */
public record Mutation<T>(T result, boolean replayed) {}
