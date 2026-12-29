package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.contract.api.CheckoutContracts.OrderParties;
import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutAddressOption;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderSettlementMode;
import com.rigour.mall.trade.api.TradeError;
import com.rigour.mall.usecase.trade.checkout.MiniOrderAddressOption.Source;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 小程序确认订单时统一选择采购主体和资格范围。 */
@Service
public class MiniCheckoutSubjects {
    private final CheckoutBuyerReads buyers;
    private final CheckoutCustomerReads customers;

    private final PaymentTerms payment;

    MiniCheckoutSubjects(CheckoutBuyerReads buyers, CheckoutCustomerReads customers, PaymentTerms payment) {
        this.payment = payment;
        this.buyers = buyers;
        this.customers = customers;
    }

    /** 按会员身份列出可选俱乐部，并指明默认或必须手选。 */
    @Transactional(readOnly = true)
    public MiniOrderClubOptions clubs(long buyerId) {
        var buyer = buyers.findActiveBuyer(buyerId);
        requireVerified(buyer);
        var items = customers.purchaseClubs(buyer.userId(), buyer.verifiedPhone()).stream()
                .map(club -> new MiniOrderClubOption(Long.toString(club.clubId()), club.clubCode(), club.clubName(),
                        club.purchaseRole(), creditRole(club.purchaseRole()))).toList();
        String defaultId = items.size() == 1 ? items.getFirst().clubId() : null;
        var modes = new java.util.ArrayList<OrderSettlementMode>();
        if (payment.cashEnabled(false)) modes.add(OrderSettlementMode.CASH);
        if (items.stream().anyMatch(MiniOrderClubOption::creditAllowed)) modes.add(OrderSettlementMode.CREDIT);
        return new MiniOrderClubOptions(items, defaultId, items.size() > 1, modes);
    }

    /** 档案地址优先，其次为原俱乐部地址簿和本人地址簿。各地址簿已按默认标记和主键排序。 */
    @Transactional(readOnly = true)
    public MiniOrderAddressOptions addresses(long buyerId, Long clubId) {
        var buyer = buyers.findActiveBuyer(buyerId);
        var club = select(buyer, clubId, false);
        var items = new ArrayList<MiniOrderAddressOption>();
        if (club != null) {
            var profile = customers.clubProfileAddress(buyerId, buyer.verifiedPhone(), club.clubId(), false);
            if (profile != null) {
                items.add(new MiniOrderAddressOption(Long.toString(profile.addressId()), profile.receiverName(),
                        mask(profile.receiverPhone()), profile.provinceCode(), profile.cityCode(), profile.districtCode(),
                        profile.detailAddress(), true, Source.CLUB_PROFILE, false, null));
            }
            for (var row : customers.clubAddresses(buyerId, buyer.verifiedPhone(), club.clubId())) {
                if (profile == null || !matchesProfile(profile, row)) {
                    append(items, row, Source.CLUB);
                }
            }
        }
        for (var row : customers.personalAddresses(buyerId)) {
            append(items, row, Source.PERSONAL);
        }
        return new MiniOrderAddressOptions(club == null ? null : Long.toString(club.clubId()), List.copyOf(items));
    }

    // 仅合并与档案完全相同的门店常用地址。必须在手机号脱敏前比较，本人地址保留独立的修改和删除入口。
    private static boolean matchesProfile(CheckoutAddress profile, CheckoutAddressOption row) {
        return Objects.equals(profile.receiverName(), row.receiverName())
                && Objects.equals(profile.receiverPhone(), row.receiverPhone())
                && Objects.equals(profile.provinceCode(), row.provinceCode())
                && Objects.equals(profile.cityCode(), row.cityCode())
                && Objects.equals(profile.districtCode(), row.districtCode())
                && Objects.equals(profile.detailAddress(), row.detailAddress());
    }

    private static void append(List<MiniOrderAddressOption> items, CheckoutAddressOption row, Source source) {
        boolean personal = source == Source.PERSONAL;
        items.add(new MiniOrderAddressOption(Long.toString(row.addressId()), row.receiverName(),
                mask(row.receiverPhone()), row.provinceCode(), row.cityCode(), row.districtCode(),
                row.detailAddress(), items.isEmpty(), source, personal, personal ? Long.toString(row.version()) : null));
    }

    /** 调用前已通过 select 复核本次采购身份。更换配送地址不改变采购归属、授信或审批人。 */
    CheckoutAddress address(CheckoutBuyer buyer, CheckoutClub club, long addressId, boolean lock) {
        if (club != null) {
            if (addressId == club.clubId()) {
                return customers.clubProfileAddress(buyer.userId(), buyer.verifiedPhone(), club.clubId(), lock);
            }
            var saved = customers.clubAddress(buyer.userId(), buyer.verifiedPhone(), club.clubId(), addressId, lock);
            if (saved != null) {
                return saved;
            }
        }
        return customers.personalAddress(buyer.userId(), addressId, lock);
    }

    /** 地址簿写操作与查询使用相同的会员核验规则，不要求多店会员为个人地址指定俱乐部。 */
    public void verifyMember(long buyerId) {
        requireVerified(buyers.findActiveBuyer(buyerId));
    }

    CheckoutClub select(CheckoutBuyer buyer, Long requestedClubId, boolean lock) {
        requireVerified(buyer);
        Long selected = requestedClubId;
        if (selected == null) {
            var clubs = customers.purchaseClubs(buyer.userId(), buyer.verifiedPhone());
            if (clubs.isEmpty()) {
                return null;
            }
            if (clubs.size() > 1) {
                throw TradeError.CLUB_SELECTION_REQUIRED.field("clubId");
            }
            selected = clubs.getFirst().clubId();
        }
        var club = customers.club(buyer.userId(), buyer.verifiedPhone(), selected, lock);
        if (club == null) {
            throw TradeError.CLUB_INVISIBLE.exception();
        }
        return club;
    }

    /** 档位、报价、发码、验证及归档前后均按同一店铺和已绑定的会员手机号复核。 */
    OrderParties parties(CheckoutBuyer buyer, CheckoutClub club, BigDecimal creditLimit, boolean lock) {
        if (club == null || !club.creditAllowed() || !creditRole(club.purchaseRole())
                || missing(club.clubName()) || missing(club.clubCode())) return null;
        var name = customers.purchaseName(buyer.userId(), buyer.verifiedPhone(), club.clubId(), lock);
        return missing(name) ? null : new OrderParties(club.clubName().strip(), club.clubCode(), name.strip(), creditLimit);
    }

    private static boolean missing(String value) {
        return value == null || value.codePoints().allMatch(c -> Character.isWhitespace(c)
                || Character.isSpaceChar(c) || Character.getType(c) == Character.FORMAT);
    }

    static boolean creditRole(String role) {
        return "OWNER".equals(role) || "MANAGER".equals(role);
    }

    PaymentTerms.CheckoutPolicy policy(boolean lock) {
        return payment.checkoutPolicy(lock);
    }

    boolean cashEnabled(boolean lock) {
        return payment.cashEnabled(lock);
    }

    String defaultCode() {
        return payment.defaultCode();
    }

    private static void requireVerified(CheckoutBuyer buyer) {
        if (buyer == null || buyer.verifiedPhone() == null || buyer.verifiedPhone().isBlank() || buyer.phoneVerifiedAt() == null) {
            throw TradeError.BUYER_PHONE_REQUIRED.exception();
        }
    }

    private static String mask(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        return phone.matches("[0-9]{11}") ? phone.substring(0, 3) + "****" + phone.substring(7) : "****";
    }
}
