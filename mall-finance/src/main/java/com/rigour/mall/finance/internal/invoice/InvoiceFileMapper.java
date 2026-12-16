package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 财务原件持久化。 */
@Mapper
interface InvoiceFileMapper extends BaseMapper<InvoiceFileRow> {}
