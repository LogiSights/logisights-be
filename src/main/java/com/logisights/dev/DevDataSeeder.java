package com.logisights.dev;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.auth.service.PasswordService;
import com.logisights.common.ParcelCity;
import com.logisights.common.UserRole;
import com.logisights.pickup.entity.PickupPointEntity;
import com.logisights.pickup.repository.PickupPointRepository;
import io.quarkus.arc.profile.IfBuildProfile;
import io.quarkus.logging.Log;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Gives an empty dev database one account per role and a pickup point in each city.
 * Only exists in dev builds, so these shared passwords can never reach production.
 */
@ApplicationScoped
@IfBuildProfile("dev")
public class DevDataSeeder {

    static final String PASSWORD = "logisights-dev";

    @Inject
    UserRepository userRepository;

    @Inject
    PickupPointRepository pickupPointRepository;

    @Inject
    PasswordService passwordService;

    @Transactional
    void seed(@Observes StartupEvent event) {
        if (userRepository.count() > 0) {
            return;
        }
        user("Amina Wanjiru", "sender@logisights.dev", "254712000001", UserRole.SENDER);
        UUID driver = user("Peter Karanja", "driver@logisights.dev", "254712000002", UserRole.DRIVER);
        userRepository.findById(driver).baseCity = ParcelCity.NAIROBI;
        user("Admin User", "admin@logisights.dev", "254712000004", UserRole.ADMIN);
        UUID agent = user("Sarah Jerop", "pickup@logisights.dev", "254712000003", UserRole.PICKUP);

        pickupPoint("Nairobi CBD", "Moi Avenue, Nairobi", ParcelCity.NAIROBI, agent);
        pickupPoint("Nyali Centre", "Links Road, Mombasa", ParcelCity.MOMBASA, null);
        pickupPoint("Kisumu Central", "Oginga Odinga Street, Kisumu", ParcelCity.KISUMU, null);
        Log.info("Seeded dev accounts (sender, driver, pickup, admin @logisights.dev), password: " + PASSWORD);
    }

    private UUID user(String name, String email, String phone, UserRole role) {
        UserEntity user = new UserEntity();
        user.name = name;
        user.email = email;
        user.phone = phone;
        user.role = role;
        user.passwordHash = passwordService.hash(PASSWORD);
        user.emailVerifiedAt = Instant.now();
        userRepository.persist(user);
        return user.id;
    }

    private void pickupPoint(String name, String address, ParcelCity city, UUID staffUserId) {
        PickupPointEntity point = new PickupPointEntity();
        point.name = name;
        point.address = address;
        point.city = city;
        point.staffUserId = staffUserId;
        pickupPointRepository.persist(point);
    }
}
