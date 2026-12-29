package com.logisights.common;

import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.util.UUID;

/** The signed-in user, read from the verified token. */
@RequestScoped
public class CurrentUser {

    @Inject
    JsonWebToken jwt;

    public UUID id() {
        return UUID.fromString(jwt.getSubject());
    }

    public UserRole role() {
        return UserRole.valueOf(jwt.getGroups().iterator().next());
    }
}
