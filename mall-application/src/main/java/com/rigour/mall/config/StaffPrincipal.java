package com.rigour.mall.config;

import com.rigour.mall.identity.api.StaffPlatform.Credentials;

import org.springframework.security.core.userdetails.User;

import java.io.Serial;
import java.util.List;

final class StaffPrincipal extends User {
    @Serial private static final long serialVersionUID = 1L;
    private final long credentialVersion;

    StaffPrincipal(Credentials c) {
        super(c.username(), c.passwordHash(), c.enabled(), true, true, !c.locked(), List.of());
        credentialVersion = c.epoch();
    }

    long credentialVersion() {
        return credentialVersion;
    }
}
