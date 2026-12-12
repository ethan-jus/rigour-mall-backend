package com.rigour.mall.foundation;

import java.util.List;

/**
 * 统一分页响应结构（符合 docs/development/api.md 契约）。
 */
public record PageResponse<T>(List<T> items, long total, int page, int size) {
    public static final int DEFAULT_PAGE = 1;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    public PageResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /**
     * 校验分页参数范围，超出约定范围抛出 400 VALIDATION_FAILED。
     */
    public static void validate(int page, int size) {
        if (page < 1) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "页码 page 必须大于等于 1");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new BizException(
                    ErrorCode.VALIDATION_FAILED,
                    "每页条数 size 必须在 1 到 " + MAX_SIZE + " 之间");
        }
    }

    public static int offset(int page, int size) {
        validate(page, size);
        return (page - 1) * size;
    }

    public static <T> PageResponse<T> of(List<T> items, long total, int page, int size) {
        return new PageResponse<>(items, total, page, size);
    }
}
