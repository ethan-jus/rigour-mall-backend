package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 财务操作记录持久化。 */
@Mapper
interface InvoiceEventMapper extends BaseMapper<InvoiceEventRow> {}
