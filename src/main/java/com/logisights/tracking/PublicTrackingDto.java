package com.logisights.tracking;

import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.parcel.entity.ParcelEntity;
import com.logisights.parcel.entity.ParcelStatusHistoryEntity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * What anyone holding a tracking ID may see. Never add names, phone numbers, addresses or
 * notes: tracking IDs are printed on parcels, and notes are free text that can hold any of those.
 */
public record PublicTrackingDto(
        String trackingId,
        ParcelStatus status,
        ParcelCity originCity,
        ParcelCity city,
        boolean toPickupPoint,
        Instant estimatedFrom,
        Instant estimatedTo,
        List<Update> updates
) {

    public record Update(ParcelStatus status, Instant at) {
    }

    static PublicTrackingDto from(ParcelEntity parcel, List<ParcelStatusHistoryEntity> history) {
        List<Update> updates = new ArrayList<>();
        for (ParcelStatusHistoryEntity entry : history) {
            // Payment adds a second entry with the same status, which means nothing to the public.
            if (updates.isEmpty() || updates.getLast().status() != entry.status) {
                updates.add(new Update(entry.status, entry.createdAt));
            }
        }
        return new PublicTrackingDto(parcel.trackingId, parcel.status, parcel.originCity, parcel.city,
                parcel.pickupPointId != null, parcel.estimatedFrom, parcel.estimatedTo, updates);
    }
}
