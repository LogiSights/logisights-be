package com.logisights.parcel.service;

import com.logisights.common.ParcelCity;
import com.logisights.common.RoadNetwork;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.logisights.common.ParcelCity.ELDORET;
import static com.logisights.common.ParcelCity.KISUMU;
import static com.logisights.common.ParcelCity.MALINDI;
import static com.logisights.common.ParcelCity.MOMBASA;
import static com.logisights.common.ParcelCity.NAIROBI;
import static com.logisights.common.ParcelCity.THIKA;
import static org.assertj.core.api.Assertions.assertThat;

class PricingServiceTest {

    private final PricingService service = new PricingService();

    PricingServiceTest() {
        service.baseCostKes = new BigDecimal("200");
        service.costPerKgKes = new BigDecimal("50");
        service.costPerKmKes = new BigDecimal("0.5");
        service.minDistanceCostKes = new BigDecimal("200");
    }

    private BigDecimal cost(ParcelCity from, ParcelCity to, String weight) {
        return service.computeCost(from, to, new BigDecimal(weight));
    }

    @Test
    void withinATownOnlyWeightCounts() {
        assertThat(cost(THIKA, THIKA, "3.5")).isEqualByComparingTo("375");
    }

    @Test
    void betweenTownsTheDistanceIsAddedWithAFloorForShortTrips() {
        assertThat(cost(NAIROBI, MOMBASA, "2")).isEqualByComparingTo("541");
        assertThat(cost(MOMBASA, NAIROBI, "2")).isEqualByComparingTo("541");
        assertThat(cost(NAIROBI, THIKA, "2")).isEqualByComparingTo("500");
    }

    @Test
    void roundsUpToAWholeShilling() {
        BigDecimal cost = cost(NAIROBI, NAIROBI, "0.333");
        assertThat(cost.scale()).isEqualTo(2);
        assertThat(cost).isEqualByComparingTo("217.00");
    }

    @Test
    void everyTownIsReachableByTheShortestWay() {
        for (ParcelCity from : ParcelCity.values()) {
            for (ParcelCity to : ParcelCity.values()) {
                assertThat(RoadNetwork.kmBetween(from, to)).isLessThan(1000);
            }
        }
        assertThat(RoadNetwork.kmBetween(KISUMU, ELDORET)).isEqualTo(118);
        assertThat(RoadNetwork.kmBetween(ELDORET, MALINDI)).isEqualTo(153 + 68 + 87 + 482 + 116);
    }

    @Test
    void theLightestParcelBetweenTownsPaysForBothDrivers() {
        BigDecimal driverPay = new BigDecimal("400");
        assertThat(service.priceList().routes()).hasSize(36).allSatisfy(route ->
                assertThat(cost(route.from(), route.to(), "0.1")).isGreaterThan(driverPay));
    }
}
