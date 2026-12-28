package com.rigour.mall.usecase.hawk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.ErrorCode;
import com.rigour.mall.hawk.api.HawkError;
import com.rigour.mall.hawk.api.MemberHawk;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MemberHawkQueriesTest {
    private static final long MEMBER = 9001L;

    @Test
    void passesOnlyVerifiedPhoneFromMemberProfileToUpstream() {
        List<String> phones = new ArrayList<>();
        var queries = new MemberHawkQueries(readers(new CheckoutBuyer(MEMBER, "UY9001", "13800000001",
                LocalDateTime.of(2026, 12, 21, 0, 0), 1L)), capturing(phones));
        assertThat(queries.clubs(MEMBER, 1, 20).items()).isEmpty();
        assertThat(queries.devices(MEMBER, "10", null, 1, 10).items()).isEmpty();
        assertThat(phones).containsExactly("13800000001", "13800000001");
    }

    @Test
    void rejectsMissingMemberOrUnverifiedPhoneBeforeCallingUpstream() {
        List<String> phones = new ArrayList<>();
        MemberHawk hawk = capturing(phones);
        for (CheckoutBuyer buyer : new CheckoutBuyer[] {
                null,
                new CheckoutBuyer(MEMBER, "UY9001", null, null, 1L),
                new CheckoutBuyer(MEMBER, "UY9001", "13800000001", null, 1L),
                new CheckoutBuyer(MEMBER, "UY9001", "01088888888", LocalDateTime.now(), 1L)}) {
            var queries = new MemberHawkQueries(readers(buyer), hawk);
            assertThatThrownBy(() -> queries.clubs(MEMBER, 1, 20)).isInstanceOfSatisfying(BizException.class, e -> {
                if (buyer == null) {
                    assertThat(e.errorCode()).isEqualTo(ErrorCode.UNAUTHENTICATED);
                } else {
                    assertThat(e.reason()).isSameAs(HawkError.MEMBER_PHONE_REQUIRED);
                    assertThat(e.httpStatus()).isEqualTo(403);
                }
            });
        }
        assertThat(phones).isEmpty();
    }

    private static CheckoutBuyerReads readers(CheckoutBuyer buyer) {
        return new CheckoutBuyerReads() {
            @Override
            public CheckoutBuyer findActiveBuyer(long userId) {
                return userId == MEMBER ? buyer : null;
            }

            @Override
            public CheckoutBuyer lockActiveBuyer(long userId) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static MemberHawk capturing(List<String> phones) {
        return new MemberHawk() {
            @Override
            public ClubPage clubs(long memberId, String verifiedPhone, int page, int size) {
                assertThat(memberId).isEqualTo(MEMBER);
                phones.add(verifiedPhone);
                return new ClubPage(List.of(), 0, page, size);
            }

            @Override
            public DevicePage devices(long memberId, String verifiedPhone, String clubId, String keyword,
                              String tab, String deviceId, int page, int size) {
                assertThat(memberId).isEqualTo(MEMBER);
                phones.add(verifiedPhone);
                return new DevicePage(List.of(), 0, page, size);
            }
        };
    }
}
