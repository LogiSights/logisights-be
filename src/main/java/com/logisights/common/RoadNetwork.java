package com.logisights.common;

import java.util.Arrays;

import static com.logisights.common.ParcelCity.ELDORET;
import static com.logisights.common.ParcelCity.KISUMU;
import static com.logisights.common.ParcelCity.MACHAKOS;
import static com.logisights.common.ParcelCity.MALINDI;
import static com.logisights.common.ParcelCity.MOMBASA;
import static com.logisights.common.ParcelCity.NAIROBI;
import static com.logisights.common.ParcelCity.NAIVASHA;
import static com.logisights.common.ParcelCity.NAKURU;
import static com.logisights.common.ParcelCity.THIKA;

/** Road distances between the towns, from OpenStreetMap. Longer trips add up the roads along the shortest way. */
public final class RoadNetwork {

    private static final int[][] KM = shortestWays();

    private RoadNetwork() {
    }

    public static int kmBetween(ParcelCity from, ParcelCity to) {
        return KM[from.ordinal()][to.ordinal()];
    }

    private static int[][] shortestWays() {
        int towns = ParcelCity.values().length;
        int[][] km = new int[towns][towns];
        for (int town = 0; town < towns; town++) {
            Arrays.fill(km[town], 100_000);
            km[town][town] = 0;
        }
        road(km, NAIROBI, THIKA, 44);
        road(km, NAIROBI, NAIVASHA, 87);
        road(km, NAIROBI, MACHAKOS, 62);
        road(km, NAIROBI, MOMBASA, 482);
        road(km, NAIVASHA, NAKURU, 68);
        road(km, NAKURU, KISUMU, 180);
        road(km, NAKURU, ELDORET, 153);
        road(km, KISUMU, ELDORET, 118);
        road(km, MACHAKOS, MOMBASA, 439);
        road(km, MOMBASA, MALINDI, 116);

        for (int via = 0; via < towns; via++) {
            for (int from = 0; from < towns; from++) {
                for (int to = 0; to < towns; to++) {
                    km[from][to] = Math.min(km[from][to], km[from][via] + km[via][to]);
                }
            }
        }
        return km;
    }

    private static void road(int[][] km, ParcelCity a, ParcelCity b, int length) {
        km[a.ordinal()][b.ordinal()] = length;
        km[b.ordinal()][a.ordinal()] = length;
    }
}
