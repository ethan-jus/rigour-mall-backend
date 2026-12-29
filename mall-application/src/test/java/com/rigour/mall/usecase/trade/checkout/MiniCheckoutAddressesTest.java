package com.rigour.mall.usecase.trade.checkout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutAddressOption;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.usecase.trade.checkout.MiniOrderAddressOption.Source;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MiniCheckoutAddressesTest {
    private static final String PHONE = "13800000081";
    private static final CheckoutAddressOption SAVED = new CheckoutAddressOption(
            3, "测试店长", PHONE, "410000", "410300", "410311", "门店路 1 号", true, 2);
    private final CheckoutBuyerReads buyers = mock(CheckoutBuyerReads.class);
    private final CheckoutCustomerReads customers = mock(CheckoutCustomerReads.class);
    private final MiniCheckoutSubjects subjects = new MiniCheckoutSubjects(buyers, customers, mock(PaymentTerms.class));

    @BeforeEach
    void selectClub() {
        when(buyers.findActiveBuyer(1)).thenReturn(new CheckoutBuyer(1, "QA", PHONE, LocalDateTime.now(), 1));
        when(customers.club(1, PHONE, 2, false)).thenReturn(
                new CheckoutClub(2, "QA", "测试门店", "MANAGER", null, null, false, true, null));
        when(customers.clubProfileAddress(1, PHONE, 2, false)).thenReturn(
                new CheckoutAddress(2, "测试店长", PHONE, "410000", "410300", "410311", "门店路 1 号", 1));
        when(customers.clubAddresses(1, PHONE, 2)).thenReturn(List.of(SAVED));
    }

    @Test
    void profileWinsEvenWhenTheDuplicateHasItsOwnDefaultFlagAndVersion() {
        assertThat(subjects.addresses(1, 2L).items()).containsExactly(new MiniOrderAddressOption(
                "2", "测试店长", "138****0081", "410000", "410300", "410311", "门店路 1 号",
                true, Source.CLUB_PROFILE, false, null));
    }

    @ParameterizedTest
    @CsvSource({
        "另一收件人,13800000081,410000,410300,410311,门店路 1 号",
        "测试店长,13899990081,410000,410300,410311,门店路 1 号",
        "测试店长,13800000081,420000,410300,410311,门店路 1 号",
        "测试店长,13800000081,410000,410100,410311,门店路 1 号",
        "测试店长,13800000081,410000,410300,410302,门店路 1 号",
        "测试店长,13800000081,410000,410300,410311,门店路 2 号"
    })
    void anyDifferenceIncludingMaskedDigitsKeepsTheOtherOption(String name, String phone, String province,
                                                               String city, String district, String detail) {
        var other = new CheckoutAddressOption(4, name, phone, province, city, district, detail, false, 1);
        when(customers.clubAddresses(1, PHONE, 2)).thenReturn(List.of(SAVED, other));
        var items = subjects.addresses(1, 2L).items();
        assertThat(items).extracting(MiniOrderAddressOption::addressId).containsExactly("2", "4");
        assertThat(items.get(1).isDefault()).isFalse();
    }

    @Test
    void anIdenticalPersonalAddressRemainsManageable() {
        var personal = new CheckoutAddressOption(5, "测试店长", PHONE, "410000", "410300", "410311", "门店路 1 号", true, 3);
        when(customers.personalAddresses(1)).thenReturn(List.of(personal));
        var items = subjects.addresses(1, 2L).items();
        assertThat(items).extracting(MiniOrderAddressOption::source).containsExactly(Source.CLUB_PROFILE, Source.PERSONAL);
        assertThat(items.get(1).editable()).isTrue();
        assertThat(items.get(1).version()).isEqualTo("3");
    }

    @Test
    void withoutProfileFirstClubAddressIsStillTheDefault() {
        when(customers.clubProfileAddress(1, PHONE, 2, false)).thenReturn(null);
        var items = subjects.addresses(1, 2L).items();
        assertThat(items).extracting(MiniOrderAddressOption::source).containsExactly(Source.CLUB);
        assertThat(items.getFirst().isDefault()).isTrue();
    }
}
