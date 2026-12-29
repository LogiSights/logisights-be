package com.logisights.parcel.dto;

import com.logisights.common.ParcelCity;

import java.math.BigDecimal;
import java.util.List;

/** Everything needed to work out a price. Each pair of towns is listed once, and costs the same both ways. */
public record PriceListDto(BigDecimal baseKes, BigDecimal perKgKes, List<Route> routes) {

    public record Route(ParcelCity from, ParcelCity to, int km, BigDecimal distanceKes) {
    }
}
