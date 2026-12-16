package com.rigour.mall.finance.internal.invoice;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 财务票据持久化。 */
@Mapper
interface InvoiceDocumentMapper extends BaseMapper<InvoiceDocumentRow> {}
