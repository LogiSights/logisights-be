package com.logisights.intelligence;

import com.logisights.auth.repository.UserRepository;
import com.logisights.common.ApiException;
import com.logisights.intelligence.dto.FlaggedParcelDto;
import com.logisights.intelligence.entity.ParcelAnomalyEntity;
import com.logisights.intelligence.repository.ParcelAnomalyRepository;
import com.logisights.parcel.dto.ParcelDto;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.repository.ParcelRepository;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Unusual bookings for an admin to look at. A flag never holds a parcel up. */
@ApplicationScoped
public class FlagService {

    private static final int MOST_SHOWN = 100;

    @Inject
    ParcelAnomalyRepository anomalyRepository;

    @Inject
    ParcelRepository parcelRepository;

    @Inject
    UserRepository userRepository;

    public List<FlaggedParcelDto> open() {
        List<ParcelAnomalyEntity> flags = anomalyRepository.findOpenFlags(MOST_SHOWN);
        Map<UUID, ParcelEntity> parcels = parcelRepository.allById(flags.stream().map(flag -> flag.parcelId).toList())
                .stream().collect(Collectors.toMap(parcel -> parcel.id, Function.identity()));
        Map<UUID, String> names = userRepository.namesById(
                parcels.values().stream().map(parcel -> parcel.senderId).collect(Collectors.toSet()));
        return flags.stream().map(flag -> {
            ParcelEntity parcel = parcels.get(flag.parcelId);
            return new FlaggedParcelDto(ParcelDto.from(parcel), names.get(parcel.senderId),
                    flag.reasons.lines().toList(), flag.createdAt);
        }).toList();
    }

    @Transactional
    public void clear(UUID parcelId, UUID adminId) {
        ParcelAnomalyEntity flag = anomalyRepository.findByIdOptional(parcelId)
                .filter(found -> found.flagged)
                .orElseThrow(() -> ApiException.notFound("This parcel is not flagged"));
        if (flag.reviewedAt == null) {
            flag.reviewedAt = Instant.now();
            flag.reviewedBy = adminId;
        }
    }
}
