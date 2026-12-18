package com.rigour.mall.usecase.trade.checkout;

import com.rigour.mall.credit.api.PaymentTerms;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.identity.api.CheckoutBuyer;
import com.rigour.mall.identity.api.CheckoutBuyerReads;
import com.rigour.mall.trade.api.OrderSettlementMode;
import java.util.List;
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

    /** 只读当前确认的俱乐部或本人地址，电话号码脱敏。 */
    @Transactional(readOnly = true)
    public MiniOrderAddressOptions addresses(long buyerId, Long clubId) {
        var buyer = buyers.findActiveBuyer(buyerId);
        var club = select(buyer, clubId, false);
        var rows = club == null ? customers.personalAddresses(buyerId)
                : customers.clubAddresses(buyerId, buyer.verifiedPhone(), club.clubId());
        return new MiniOrderAddressOptions(club == null ? null : Long.toString(club.clubId()),
                rows.stream().map(row -> new MiniOrderAddressOption(Long.toString(row.addressId()), row.receiverName(),
                        mask(row.receiverPhone()), row.provinceCode(), row.cityCode(), row.districtCode(),
                        row.detailAddress(), row.defaultAddress())).toList());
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
                throw BizException.badRequest("clubId", "当前有多个可采购俱乐部，请先选择俱乐部");
            }
            selected = clubs.getFirst().clubId();
        }
        var club = customers.club(buyer.userId(), buyer.verifiedPhone(), selected, lock);
        if (club == null) {
            throw BizException.notFound("所选俱乐部不存在或无采购权限，请重新选择俱乐部");
        }
        return club;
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
            throw BizException.forbidden("请先完成下单手机号核验");
        }
    }

    private static String mask(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        return phone.matches("[0-9]{11}") ? phone.substring(0, 3) + "****" + phone.substring(7) : "****";
    }
}
