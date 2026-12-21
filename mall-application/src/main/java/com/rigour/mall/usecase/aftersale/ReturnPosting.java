package com.rigour.mall.usecase.aftersale;

import com.rigour.mall.foundation.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;

/** 财务冲突不能撤销已入库的实物。未过账时销售可在核实后重试，原单清算键保证不重复。 */
@Service
class ReturnPosting {
    private static final Logger LOG = LoggerFactory.getLogger(ReturnPosting.class);
    private final AfterSaleFulfillment fulfillment;

    ReturnPosting(AfterSaleFulfillment fulfillment) {
        this.fulfillment = fulfillment;
    }

    @TransactionalEventListener
    public void received(AfterSaleFulfillment.Received event) {
        try {
            fulfillment.post(event);
        } catch (BizException conflict) {
            LOG.warn("退货已入库，清算待核实，售后单号 {}，状态 {}", event.no(), conflict.httpStatus());
        }
    }
}
