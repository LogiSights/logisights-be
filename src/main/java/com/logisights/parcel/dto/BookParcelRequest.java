package com.logisights.parcel.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.DecimalMax;
import com.logisights.common.FeePayer;
import com.logisights.common.ParcelCity;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.UUID;

public record BookParcelRequest(
        @NotBlank String recipientName,
        @NotBlank @Pattern(regexp = "^254[17]\\d{8}$", message = "Recipient phone must be in format 2547XXXXXXXX or 2541XXXXXXXX")
        String recipientPhone,
        @Email String recipientEmail,
        @NotBlank String destinationAddress,
        @NotNull ParcelCity originCity,
        @NotNull ParcelCity city,
        @NotNull @DecimalMin(value = "0.1", message = "Weight must be greater than 0") BigDecimal weightKg,
        @Positive BigDecimal lengthCm,
        @Positive BigDecimal widthCm,
        @Positive BigDecimal heightCm,
        @NotNull @Pattern(regexp = "STANDARD|EXPRESS|FRAGILE", message = "Parcel type must be STANDARD, EXPRESS or FRAGILE")
        String parcelType,
        UUID pickupPointId,
        /* The sender pays unless this says otherwise. */
        FeePayer feePayer,
        @Positive @DecimalMax(value = "100000", message = "We collect up to Ksh 100,000 for one parcel")
        @Digits(integer = 6, fraction = 0, message = "Use whole shillings for the goods") BigDecimal goodsAmountKes
) {
}
