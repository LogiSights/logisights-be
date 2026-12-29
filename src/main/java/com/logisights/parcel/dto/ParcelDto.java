package com.logisights.parcel.dto;

import com.logisights.common.FeePayer;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import com.logisights.parcel.entity.ParcelEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ParcelDto(
        UUID id,
        String trackingId,
        UUID senderId,
        String recipientName,
        String recipientPhone,
        String recipientEmail,
        String destinationAddress,
        ParcelCity originCity,
        ParcelCity city,
        BigDecimal weightKg,
        String parcelType,
        UUID pickupPointId,
        ParcelStatus status,
        BigDecimal costKes,
        boolean paid,
        /* Whether a driver may collect it. */
        boolean ready,
        FeePayer feePayer,
        BigDecimal goodsAmountKes,
        /* What the recipient still has to pay on delivery. */
        BigDecimal toCollectKes,
        UUID driverId,
        UUID nextDriverId,
        boolean handedOver,
        Instant estimatedFrom,
        Instant estimatedTo,
        Instant createdAt,
        Instant updatedAt
) {
    public static ParcelDto from(ParcelEntity e) {
        return new ParcelDto(e.id, e.trackingId, e.senderId, e.recipientName, e.recipientPhone, e.recipientEmail,
                e.destinationAddress, e.originCity, e.city, e.weightKg, e.parcelType, e.pickupPointId,
                e.status, e.costKes, e.paidAt != null, e.readyAt != null, e.feePayer, e.goodsAmountKes,
                e.toCollectKes(), e.driverId, e.nextDriverId, e.handedOverAt != null, e.estimatedFrom, e.estimatedTo,
                e.createdAt, e.updatedAt);
    }
}
