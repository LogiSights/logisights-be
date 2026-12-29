package com.logisights.admin.service;

import com.logisights.cash.CashService;
import com.logisights.admin.dto.*;
import com.logisights.auth.dto.UserDto;
import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.common.UserRole;
import com.logisights.common.UserStatus;
import com.logisights.dispatch.DispatchService;
import com.logisights.notification.MailSender;
import com.logisights.parcel.dto.ParcelDto;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import com.logisights.pickup.entity.PickupPointEntity;
import com.logisights.pickup.repository.PickupPointRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@ApplicationScoped
public class AdminService {

    private static final int MAX_PAGE_SIZE = 100;

    @Inject
    UserRepository userRepository;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    PickupPointRepository pickupPointRepository;

    @Inject
    EntityManager entityManager;

    @Inject
    MailSender mailSender;

    @Inject
    DispatchService dispatchService;

    @Inject
    CashService cashService;

    public List<UserDto> listUsers() {
        return userRepository.listAll().stream().map(UserDto::from).collect(Collectors.toList());
    }

    @Transactional
    public UserDto updateUserStatus(UUID userId, UserStatus status) {
        if (status == UserStatus.PENDING) {
            throw ApiException.badRequest("An account can only be approved, suspended or restored");
        }
        UserEntity user = userRepository.findByIdOptional(userId)
                .orElseThrow(() -> ApiException.notFound("User not found"));

        UserStatus previous = user.status;
        user.status = status;
        if (previous == UserStatus.PENDING) {
            mailSender.sendAccountDecision(user.email, user.name, status == UserStatus.ACTIVE);
        } else if (status == UserStatus.SUSPENDED && previous != UserStatus.SUSPENDED) {
            mailSender.sendAccountSuspended(user.email, user.name);
        }
        if (status == UserStatus.SUSPENDED && user.role == UserRole.DRIVER) {
            takeOffDuty(user);
        }

        return UserDto.from(user);
    }

    private void takeOffDuty(UserEntity driver) {
        driver.available = false;
        // Written first, so automatic assignment cannot pick this driver again after the release.
        userRepository.flush();
        if (parcelRepository.releaseUncollected(driver.id) > 0) {
            dispatchService.assignSoon();
        }
    }

    @Transactional
    public UserDto updateDriverCity(UUID driverId, ParcelCity city) {
        UserEntity driver = userRepository.lockDriver(driverId)
                .orElseThrow(() -> ApiException.notFound("Driver not found"));
        driver.baseCity = city;
        dispatchService.assignSoon();
        return UserDto.from(driver);
    }

    public AdminParcelPageDto listParcels(ParcelStatus status, ParcelCity city, boolean needsDriver, int page, int size) {
        int safeSize = Math.clamp(size, 1, MAX_PAGE_SIZE);
        int safePage = Math.max(page, 0);
        var query = parcelRepository.search(status, city, needsDriver);
        long total = query.count();
        List<ParcelEntity> parcels = query.page(safePage, safeSize).list();
        Map<UUID, String> names = userRepository.namesById(parcels.stream()
                .flatMap(parcel -> Stream.of(parcel.senderId, parcel.driverId, parcel.nextDriverId))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
        List<AdminParcelDto> items = parcels.stream()
                .map(parcel -> new AdminParcelDto(ParcelDto.from(parcel), names.get(parcel.senderId),
                        parcel.driverId == null ? null : names.get(parcel.driverId),
                        parcel.nextDriverId == null ? null : names.get(parcel.nextDriverId), parcel.autoAssigned))
                .toList();
        return new AdminParcelPageDto(items, total, safePage, safeSize);
    }

    public List<AdminDriverDto> listDrivers() {
        Map<UUID, Long> open = parcelRepository.countOpenByDriver();
        Map<UUID, BigDecimal> held = cashService.heldByUser();
        return userRepository.list("role = ?1 and status = ?2 order by available desc, name",
                        UserRole.DRIVER, UserStatus.ACTIVE).stream()
                .map(driver -> new AdminDriverDto(driver.id, driver.name, driver.phone, driver.baseCity, driver.available,
                        open.getOrDefault(driver.id, 0L), held.getOrDefault(driver.id, BigDecimal.ZERO)))
                .toList();
    }

    public List<AdminPickupPointDto> listPickupPoints() {
        List<PickupPointEntity> points = pickupPointRepository.findByCity(null);
        Map<UUID, String> names = userRepository.namesById(points.stream()
                .map(point -> point.staffUserId).filter(Objects::nonNull).collect(Collectors.toSet()));
        return points.stream().map(point -> toDto(point, names.get(point.staffUserId))).toList();
    }

    @Transactional
    public AdminPickupPointDto createPickupPoint(SavePickupPointRequest request) {
        PickupPointEntity point = new PickupPointEntity();
        AdminPickupPointDto saved = apply(point, request);
        pickupPointRepository.persist(point);
        return toDto(point, saved.staffName());
    }

    @Transactional
    public AdminPickupPointDto updatePickupPoint(UUID id, SavePickupPointRequest request) {
        PickupPointEntity point = pickupPointRepository.findByIdOptional(id)
                .orElseThrow(() -> ApiException.notFound("Pickup point not found"));
        if (point.city != request.city() && parcelRepository.count("pickupPointId", id) > 0) {
            throw ApiException.conflict("Parcels are booked to this pickup point, so its city cannot change");
        }
        return apply(point, request);
    }

    private AdminPickupPointDto apply(PickupPointEntity point, SavePickupPointRequest request) {
        String staffName = null;
        if (request.staffUserId() != null) {
            staffName = userRepository.findByIdOptional(request.staffUserId())
                    .filter(user -> user.role == UserRole.PICKUP)
                    .filter(user -> user.status == UserStatus.ACTIVE || user.id.equals(point.staffUserId))
                    .orElseThrow(() -> ApiException.badRequest("Choose an approved pickup agent for this point"))
                    .name;
        }
        point.name = request.name().trim();
        point.address = request.address().trim();
        point.city = request.city();
        point.staffUserId = request.staffUserId();
        return toDto(point, staffName);
    }

    private static AdminPickupPointDto toDto(PickupPointEntity point, String staffName) {
        return new AdminPickupPointDto(point.id, point.name, point.address, point.city, point.staffUserId, staffName);
    }

    public AdminStatsSummaryDto summary() {
        long totalUsers = userRepository.count();
        long activeDrivers = userRepository.count("role = ?1 and status = ?2", UserRole.DRIVER, UserStatus.ACTIVE);

        long parcelsToday = ((Number) entityManager.createNativeQuery(
                        "select count(*) from parcels where created_at::date = current_date")
                .getSingleResult()).longValue();

        Object revenueTodayRaw = entityManager.createNativeQuery(
                        "select coalesce(sum(cost_kes), 0) from parcels where paid_at::date = current_date")
                .getSingleResult();
        BigDecimal revenueToday = revenueTodayRaw instanceof BigDecimal bd ? bd : new BigDecimal(revenueTodayRaw.toString());

        return new AdminStatsSummaryDto(totalUsers, activeDrivers, parcelsToday, revenueToday);
    }

    @SuppressWarnings("unchecked")
    public List<DeliveryTrendPointDto> deliveryTrend(int days) {
        List<Object[]> rows = entityManager.createNativeQuery(
                        "select created_at::date as day, count(*) from parcel_status_history " +
                                "where status = 'DELIVERED' and created_at >= current_date - :days " +
                                "group by day order by day")
                .setParameter("days", days)
                .getResultList();
        return rows.stream()
                .map(r -> new DeliveryTrendPointDto((LocalDate) r[0], ((Number) r[1]).longValue()))
                .collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    public List<StatusBreakdownDto> statusBreakdown() {
        List<Object[]> rows = entityManager.createNativeQuery(
                        "select status, count(*) from parcels group by status")
                .getResultList();
        return rows.stream()
                .map(r -> new StatusBreakdownDto(
                        ParcelStatus.valueOf((String) r[0]),
                        ((Number) r[1]).longValue()))
                .collect(Collectors.toList());
    }

    @SuppressWarnings("unchecked")
    public List<TopCityDto> topCities() {
        List<Object[]> rows = entityManager.createNativeQuery(
                        "select city, count(*) from parcels group by city order by count(*) desc")
                .getResultList();
        return rows.stream()
                .map(r -> new TopCityDto(
                        ParcelCity.valueOf((String) r[0]),
                        ((Number) r[1]).longValue()))
                .collect(Collectors.toList());
    }
}
