package com.rigour.mall.customer.internal;

import com.rigour.mall.customer.api.CheckoutAddress;
import com.rigour.mall.customer.api.PersonalAddresses;
import com.rigour.mall.foundation.BizException;
import com.rigour.mall.foundation.IdGenerator;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class DatabasePersonalAddresses implements PersonalAddresses {
    private final PersonalAddressMapper addresses;
    private final ClubMapper regions;
    private final IdGenerator ids;

    DatabasePersonalAddresses(PersonalAddressMapper addresses, ClubMapper regions, IdGenerator ids) {
        this.addresses = addresses;
        this.regions = regions;
        this.ids = ids;
    }

    @Override
    public long create(long userId, Details details) {
        long id = ids.nextId();
        addresses.insert(userId, id, validate(details));
        return id;
    }

    @Override
    public long update(long userId, long addressId, long version, Details changes) {
        var old = current(userId, addressId, version);
        var next = validate(new Details(
                Objects.requireNonNullElse(changes.receiverName(), old.receiverName()),
                Objects.requireNonNullElse(changes.receiverPhone(), old.receiverPhone()),
                Objects.requireNonNullElse(changes.provinceCode(), old.provinceCode()),
                Objects.requireNonNullElse(changes.cityCode(), old.cityCode()),
                Objects.requireNonNullElse(changes.districtCode(), old.districtCode()),
                Objects.requireNonNullElse(changes.detailAddress(), old.detailAddress())));
        if (addresses.update(userId, addressId, version, next) != 1) {
            throw stale();
        }
        return version + 1;
    }

    @Override
    public void delete(long userId, long addressId, long version) {
        current(userId, addressId, version);
        if (addresses.delete(userId, addressId, version) != 1) {
            throw stale();
        }
    }

    private CheckoutAddress current(long userId, long addressId, long version) {
        // 先按本人归属取锁，与下单复制地址时的共享锁互斥，避免覆盖并发编辑。
        var address = addresses.lock(userId, addressId);
        if (address == null) {
            throw BizException.notFound("个人收货地址不存在或已删除");
        }
        if (address.version() != version) {
            throw stale();
        }
        return address;
    }

    private static BizException stale() {
        return BizException.versionConflict("收货地址已变更，请刷新后重试");
    }

    private Details validate(Details input) {
        if (input.receiverName().isBlank() || input.detailAddress().isBlank()) {
            throw BizException.badRequest("收货人和详细地址不能为空");
        }
        if (!input.receiverPhone().matches("1[3-9][0-9]{9}")) {
            throw BizException.badRequest("receiverPhone", "请填写正确的 11 位收货手机号");
        }
        if (!regions.validRegion(input.provinceCode(), input.cityCode(), input.districtCode())) {
            throw BizException.badRequest("请选择有效且相互匹配的省、市、区县");
        }
        return new Details(input.receiverName().strip(), input.receiverPhone(), input.provinceCode(),
                input.cityCode(), input.districtCode(), input.detailAddress().strip());
    }
}
