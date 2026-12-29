package com.logisights.auth.service;

import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.UserStatus;
import io.quarkus.security.identity.SecurityIdentity;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.resteasy.reactive.server.ServerRequestFilter;

import java.util.UUID;

/**
 * A token stays valid for its whole lifetime, so without this check a suspended user
 * would keep full access until it expired.
 */
public class ActiveUserFilter {

    @Inject
    SecurityIdentity identity;

    @Inject
    UserRepository userRepository;

    @ServerRequestFilter
    public void requireActiveUser() {
        if (identity.isAnonymous() || !(identity.getPrincipal() instanceof JsonWebToken jwt)) {
            return;
        }
        boolean active = userRepository.findByIdOptional(UUID.fromString(jwt.getSubject()))
                .map(user -> user.status == UserStatus.ACTIVE)
                .orElse(false);
        if (!active) {
            throw ApiException.unauthorized("This account is not active");
        }
    }
}
