package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.CheckoutAddressOption;
import com.rigour.mall.customer.api.CheckoutClub;
import com.rigour.mall.customer.api.CheckoutClubOption;
import com.rigour.mall.customer.api.CheckoutCustomerReads;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 下单时复核客户域地址、俱乐部及采购角色。 */
@Service
class DatabaseCheckoutCustomers implements CheckoutCustomerReads {
    private final CheckoutCustomerMapper customers;

    DatabaseCheckoutCustomers(CheckoutCustomerMapper customers) {
        this.customers = customers;
    }

    @Override
    public CheckoutAddress personalAddress(long userId, long addressId, boolean lock) {
        requireWriteTransaction(lock);
        return customers.personalAddress(userId, addressId, lock);
    }

    @Override
    public CheckoutClub club(long userId, String verifiedPhone, long clubId, boolean lock) {
        requireWriteTransaction(lock);
        return verifiedPhone == null || verifiedPhone.isBlank() ? null
                : customers.club(userId, verifiedPhone, clubId, lock);
    }

    @Override
    public String purchaseName(long userId, String verifiedPhone, long clubId, boolean lock) {
        requireWriteTransaction(lock);
        return verifiedPhone == null || verifiedPhone.isBlank() ? null
                : customers.purchaseName(userId, verifiedPhone, clubId, lock);
    }

    @Override
    public CheckoutAddress clubAddress(long userId, String verifiedPhone, long clubId, long addressId, boolean lock) {
        requireWriteTransaction(lock);
        return verifiedPhone == null || verifiedPhone.isBlank() ? null
                : customers.clubAddress(userId, verifiedPhone, clubId, addressId, lock);
    }

    @Override
    public CheckoutAddress clubProfileAddress(long userId, String verifiedPhone, long clubId, boolean lock) {
        requireWriteTransaction(lock);
        return verifiedPhone == null || verifiedPhone.isBlank() ? null
                : customers.clubProfileAddress(userId, verifiedPhone, clubId, lock);
    }

    @Override
    public List<CheckoutClubOption> purchaseClubs(long userId, String verifiedPhone) {
        return verifiedPhone == null || verifiedPhone.isBlank() ? List.of()
                : customers.purchaseClubs(userId, verifiedPhone);
    }

    @Override
    public List<CheckoutAddressOption> personalAddresses(long userId) {
        return customers.personalAddresses(userId);
    }

    @Override
    public List<CheckoutAddressOption> clubAddresses(long userId, String verifiedPhone, long clubId) {
        return verifiedPhone == null || verifiedPhone.isBlank() ? List.of()
                : customers.clubAddresses(userId, verifiedPhone, clubId);
    }

    private static void requireWriteTransaction(boolean lock) {
        if (lock && (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly())) {
            throw new IllegalStateException("下单共享锁必须处于当前写事务中");
        }
    }

    @Override
    public Long originalClubId(String clubCode) {
        return customers.originalClubId(clubCode);
    }

    @Override
    public String preferredMemberName(long userId, String verifiedPhone) {
        return verifiedPhone == null || verifiedPhone.isBlank() ? null
                : customers.preferredMemberName(userId, verifiedPhone);
    }
}
