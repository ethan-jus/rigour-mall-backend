package com.rigour.mall.usecase.aftersale;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;

class ReturnPostingTest {
    @Test
    void postingFailureCannotTurnCommittedInspectionIntoFailedResponse() {
        var event = new AfterSaleFulfillment.Received("DD123", "SH456");
        for (var failure : List.of(new CannotCreateTransactionException("连接池暂时不可用"),
                new DataAccessResourceFailureException("连接中断"))) {
            var fulfillment = mock(AfterSaleFulfillment.class);
            doThrow(failure).when(fulfillment).post(event);
            var posting = new ReturnPosting(fulfillment);
            assertThatCode(() -> posting.received(event)).doesNotThrowAnyException();
            verify(fulfillment).post(event);
        }
    }
}
