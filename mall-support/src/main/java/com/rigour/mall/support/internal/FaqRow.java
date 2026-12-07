package com.rigour.mall.support.internal;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.IdType;

@TableName("support_faq")
public record FaqRow(@TableId(type = IdType.INPUT) String id, String question, String answer,
                     String category, boolean enabled, long version) {}
