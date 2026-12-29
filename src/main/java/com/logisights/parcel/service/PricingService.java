package com.logisights.parcel.service;

import com.logisights.common.ParcelCity;
import com.logisights.common.RoadNetwork;
import com.logisights.parcel.dto.PriceListDto;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * The only place that sets a price: a base, an amount per kilogram and, between towns, an amount for the distance.
 * The website shows the same numbers from {@link #priceList()}, so a changed setting changes both.
 * Rounded up to a whole shilling because M-Pesa cannot charge cents.
 */
@ApplicationScoped
public class PricingService {

    @ConfigProperty(name = "pricing.base-cost-kes")
    BigDecimal baseCostKes;

    @ConfigProperty(name = "pricing.cost-per-kg-kes")
    BigDecimal costPerKgKes;

    @ConfigProperty(name = "pricing.cost-per-km-kes")
    BigDecimal costPerKmKes;

    /** Two drivers handle a home delivery in another town however near it is, so short trips have a floor. */
    @ConfigProperty(name = "pricing.min-distance-cost-kes")
    BigDecimal minDistanceCostKes;

    public BigDecimal computeCost(ParcelCity from, ParcelCity to, BigDecimal weightKg) {
        return baseCostKes.add(costPerKgKes.multiply(weightKg))
                .add(distanceCost(from, to))
                .setScale(0, RoundingMode.CEILING)
                .setScale(2);
    }

    public PriceListDto priceList() {
        List<PriceListDto.Route> routes = new ArrayList<>();
        ParcelCity[] towns = ParcelCity.values();
        for (int i = 0; i < towns.length; i++) {
            for (int j = i + 1; j < towns.length; j++) {
                routes.add(new PriceListDto.Route(towns[i], towns[j], RoadNetwork.kmBetween(towns[i], towns[j]),
                        distanceCost(towns[i], towns[j])));
            }
        }
        return new PriceListDto(baseCostKes, costPerKgKes, routes);
    }

    private BigDecimal distanceCost(ParcelCity from, ParcelCity to) {
        if (from == to) {
            return BigDecimal.ZERO;
        }
        return costPerKmKes.multiply(BigDecimal.valueOf(RoadNetwork.kmBetween(from, to))).max(minDistanceCostKes);
    }
}
