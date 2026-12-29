package com.logisights.driver.service;

import com.logisights.cash.CashService;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.dispatch.DispatchService;
import com.logisights.driver.dto.DriverEarningsSummaryDto;
import com.logisights.driver.repository.DriverEarningsRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

@ApplicationScoped
public class DriverService {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    @Inject
    DriverEarningsRepository driverEarningsRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    DispatchService dispatchService;

    @Inject
    CashService cashService;

    public DriverEarningsSummaryDto earningsSummary(UUID driverId) {
        var earnings = driverEarningsRepository.findByDriver(driverId);
        var total = driverEarningsRepository.totalForDriver(driverId);
        Instant today = LocalDate.now(NAIROBI).atStartOfDay(NAIROBI).toInstant();
        // One parcel can pay twice, once for the long trip and once for the delivery.
        long completed = earnings.stream().map(e -> e.parcelId).distinct().count();
        long deliveredToday = earnings.stream().filter(e -> !e.createdAt.isBefore(today))
                .map(e -> e.parcelId).distinct().count();
        boolean available = userRepository.findByIdOptional(driverId).map(user -> user.available).orElse(false);
        return new DriverEarningsSummaryDto(driverId, available, total, completed, deliveredToday,
                cashService.heldBy(driverId));
    }

    @Transactional
    public DriverEarningsSummaryDto setAvailable(UUID driverId, boolean available) {
        userRepository.findByIdOptional(driverId)
                .orElseThrow(() -> ApiException.notFound("Driver not found"))
                .available = available;
        if (available) {
            dispatchService.assignSoon();
        }
        return earningsSummary(driverId);
    }
}
