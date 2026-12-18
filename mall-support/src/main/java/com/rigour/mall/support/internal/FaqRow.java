package com.rigour.mall.support.internal;

public record FaqRow(
        Long id,
        String faqType,
        String category,
        String question,
        String answer,
        int sortOrder,
        boolean enabled,
        boolean deleted,
        long version) {}
