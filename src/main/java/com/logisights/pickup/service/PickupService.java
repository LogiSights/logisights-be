package com.logisights.pickup.service;

import com.logisights.auth.entity.UserEntity;
import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.common.PickupActivityAction;
import com.logisights.common.PickupItemStatus;
import com.logisights.notification.MailSender;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import com.logisights.parcel.service.ParcelService;
import com.logisights.pickup.dto.PickupActivityDto;
import com.logisights.pickup.dto.PickupInventoryDto;
import com.logisights.pickup.dto.PickupPointDto;
import com.logisights.pickup.dto.PickupSummaryDto;
import com.logisights.pickup.dto.RecordActivityRequest;
import com.logisights.pickup.entity.PickupActivityLogEntity;
import com.logisights.pickup.entity.PickupInventoryEntity;
import com.logisights.pickup.entity.PickupPointEntity;
import com.logisights.pickup.repository.PickupActivityLogRepository;
import com.logisights.pickup.repository.PickupInventoryRepository;
import com.logisights.pickup.repository.PickupPointRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Everything here is limited to the pickup points the signed-in agent is assigned to. */
@ApplicationScoped
public class PickupService {

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");
    private static final int RECENT_ACTIVITY = 20;

    @Inject
    PickupInventoryRepository inventoryRepository;

    @Inject
    PickupActivityLogRepository activityLogRepository;

    @Inject
    PickupPointRepository pickupPointRepository;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    ParcelService parcelService;

    @Inject
    MailSender mailSender;

    public List<PickupPointDto> listPoints(ParcelCity city) {
        return pickupPointRepository.findByCity(city).stream().map(PickupPointDto::from).toList();
    }

    public List<PickupPointDto> pointsFor(UUID staffUserId) {
        return pickupPointRepository.findByStaff(staffUserId).stream().map(PickupPointDto::from).toList();
    }

    public List<PickupInventoryDto> inventoryFor(UUID staffUserId) {
        List<PickupInventoryEntity> items = inventoryRepository.findWaiting(pointIds(staffUserId));
        Map<UUID, ParcelEntity> parcels = parcelsById(items.stream().map(item -> item.parcelId).toList());
        return items.stream().map(item -> PickupInventoryDto.from(item, parcels.get(item.parcelId))).toList();
    }

    public List<PickupActivityDto> recentActivity(UUID staffUserId) {
        List<PickupActivityLogEntity> logs = activityLogRepository.findRecent(pointIds(staffUserId), RECENT_ACTIVITY);
        Map<UUID, ParcelEntity> parcels = parcelsById(logs.stream().map(log -> log.parcelId).toList());
        Map<UUID, String> staff = userRepository.namesById(
                logs.stream().map(log -> log.staffUserId).collect(Collectors.toSet()));
        return logs.stream()
                .map(log -> PickupActivityDto.from(log, parcels.get(log.parcelId).trackingId, staff.get(log.staffUserId)))
                .toList();
    }

    public PickupSummaryDto summary(UUID staffUserId) {
        Set<UUID> points = pointIds(staffUserId);
        Instant today = LocalDate.now(NAIROBI).atStartOfDay(NAIROBI).toInstant();
        return new PickupSummaryDto(
                inventoryRepository.findWaiting(points).size(),
                activityLogRepository.countSince(points, PickupActivityAction.CHECK_IN, today),
                activityLogRepository.countSince(points, PickupActivityAction.CHECK_OUT, today));
    }

    @Transactional
    public PickupActivityDto recordActivity(UUID staffUserId, RecordActivityRequest request) {
        ParcelEntity parcel = parcelRepository.lockByTrackingId(request.trackingId().trim().toUpperCase())
                .filter(p -> p.pickupPointId != null && pointIds(staffUserId).contains(p.pickupPointId))
                .orElseThrow(() -> ApiException.notFound(
                        "No parcel for your pickup point has the tracking ID " + request.trackingId()));

        if (request.action() == PickupActivityAction.CHECK_IN) {
            checkIn(parcel, staffUserId);
        } else {
            checkOut(parcel, staffUserId);
        }

        PickupActivityLogEntity log = new PickupActivityLogEntity();
        log.pickupPointId = parcel.pickupPointId;
        log.staffUserId = staffUserId;
        log.parcelId = parcel.id;
        log.action = request.action();
        activityLogRepository.persist(log);

        UserEntity staff = userRepository.findById(staffUserId);
        return PickupActivityDto.from(log, parcel.trackingId, staff == null ? null : staff.name);
    }

    private void checkIn(ParcelEntity parcel, UUID staffUserId) {
        PickupPointEntity point = pickupPointRepository.findById(parcel.pickupPointId);
        parcelService.changeStatus(parcel, staffUserId, ParcelStatus.READY_FOR_PICKUP, "Arrived at " + point.name);

        PickupInventoryEntity item = new PickupInventoryEntity();
        item.parcelId = parcel.id;
        item.pickupPointId = parcel.pickupPointId;
        inventoryRepository.persist(item);

        if (parcel.recipientEmail != null && !parcel.recipientEmail.isBlank()) {
            mailSender.sendPickupReady(parcel.recipientEmail, parcel.recipientName, parcel.trackingId,
                    point.name, point.address);
        }
    }

    private void checkOut(ParcelEntity parcel, UUID staffUserId) {
        PickupInventoryEntity item = inventoryRepository.findWaitingParcel(parcel.id)
                .orElseThrow(() -> ApiException.conflict("Check this parcel in before handing it over"));
        parcelService.changeStatus(parcel, staffUserId, ParcelStatus.DELIVERED, "Collected by the recipient");
        item.status = PickupItemStatus.PICKED_UP;
    }

    private Set<UUID> pointIds(UUID staffUserId) {
        return pickupPointRepository.findByStaff(staffUserId).stream().map(p -> p.id).collect(Collectors.toSet());
    }

    private Map<UUID, ParcelEntity> parcelsById(List<UUID> ids) {
        return parcelRepository.allById(ids).stream().collect(Collectors.toMap(p -> p.id, p -> p));
    }
}
