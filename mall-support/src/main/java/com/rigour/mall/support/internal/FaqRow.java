package com.rigour.mall.support.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("support_faq")
public record FaqRow(
        @TableId(type = IdType.INPUT) Long id,
        String faqType,
        String category,
        String question,
        String answer,
        int sortOrder,
        boolean enabled,
        boolean deleted,
        long version) {}
