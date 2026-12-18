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
            throw new BizException.InvalidField(ErrorCode.VALIDATION_FAILED, "page", "页码从 1 开始");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new BizException.InvalidField(
                    ErrorCode.VALIDATION_FAILED, "size", "每页条数应为 1 至 " + MAX_SIZE + " 条");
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
