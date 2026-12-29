package com.logisights.parcel.entity;

import com.logisights.common.FeePayer;
import com.logisights.common.ParcelCity;
import com.logisights.common.ParcelStatus;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parcels")
public class ParcelEntity extends PanacheEntityBase {

    @Id
    @GeneratedValue
    public UUID id;

    @Column(name = "tracking_id")
    public String trackingId;

    @Column(name = "sender_id")
    public UUID senderId;

    @Column(name = "recipient_name")
    public String recipientName;

    @Column(name = "recipient_phone")
    public String recipientPhone;

    @Column(name = "recipient_email")
    public String recipientEmail;

    @Column(name = "destination_address")
    public String destinationAddress;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin_city")
    public ParcelCity originCity;

    @Enumerated(EnumType.STRING)
    public ParcelCity city;

    @Column(name = "weight_kg")
    public BigDecimal weightKg;

    @Column(name = "length_cm")
    public BigDecimal lengthCm;

    @Column(name = "width_cm")
    public BigDecimal widthCm;

    @Column(name = "height_cm")
    public BigDecimal heightCm;

    @Column(name = "parcel_type")
    public String parcelType;

    @Column(name = "pickup_point_id")
    public UUID pickupPointId;

    @Enumerated(EnumType.STRING)
    public ParcelStatus status = ParcelStatus.PENDING;

    @Column(name = "cost_kes")
    public BigDecimal costKes;

    @Enumerated(EnumType.STRING)
    @Column(name = "fee_payer")
    public FeePayer feePayer = FeePayer.SENDER;

    /** What the recipient pays for the goods, which we pass on to the sender. */
    @Column(name = "goods_amount_kes")
    public BigDecimal goodsAmountKes = BigDecimal.ZERO;

    /** When the recipient paid what they owe on delivery. */
    @Column(name = "collected_at")
    public Instant collectedAt;

    /** When a driver may collect it: once the sender has paid, or at booking when the recipient pays. */
    @Column(name = "ready_at")
    public Instant readyAt;

    /** When the delivery fee was confirmed, or null while it is still owed. */
    @Column(name = "paid_at")
    public Instant paidAt;

    @Column(name = "driver_id")
    public UUID driverId;

    /** Who should take the parcel over in the destination city, until they confirm they have it. */
    @Column(name = "next_driver_id")
    public UUID nextDriverId;

    /** When a driver in the destination city took over. */
    @Column(name = "handed_over_at")
    public Instant handedOverAt;

    /** When the latest driver was chosen, for collection or for taking over. */
    @Column(name = "assigned_at")
    public Instant assignedAt;

    /** Whether the current driver was picked by the system rather than by an admin. */
    @Column(name = "auto_assigned")
    public boolean autoAssigned;

    /** The range the parcel should arrive in, or null when there is no estimate. */
    @Column(name = "estimated_from")
    public Instant estimatedFrom;

    @Column(name = "estimated_to")
    public Instant estimatedTo;

    @Column(name = "delivery_pin")
    public String deliveryPin;

    @Column(name = "pin_failed_attempts")
    public int pinFailedAttempts;

    @Column(name = "pin_locked_until")
    public Instant pinLockedUntil;

    @Column(name = "created_at")
    public Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    public Instant updatedAt = Instant.now();

    public boolean isBetweenCities() {
        return originCity != city;
    }

    /** At a pickup point the agent takes over instead, so the first driver goes all the way. */
    public boolean needsTakeover() {
        return isBetweenCities() && pickupPointId == null && handedOverAt == null;
    }

    /** Everything the recipient pays on delivery, whether or not they have paid it yet. */
    public BigDecimal collectionKes() {
        return feePayer == FeePayer.RECIPIENT ? goodsAmountKes.add(costKes) : goodsAmountKes;
    }

    /** What the recipient still has to pay. */
    public BigDecimal toCollectKes() {
        return collectedAt == null ? collectionKes() : BigDecimal.ZERO;
    }

    public boolean owesOnDelivery() {
        return toCollectKes().signum() > 0;
    }

    /** Ready and not given to anyone yet, or arrived in another city with nobody chosen to take it over. */
    public boolean waitsForDriver() {
        return switch (status) {
            case PENDING -> readyAt != null && driverId == null;
            case ARRIVED -> needsTakeover() && nextDriverId == null;
            default -> false;
        };
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
