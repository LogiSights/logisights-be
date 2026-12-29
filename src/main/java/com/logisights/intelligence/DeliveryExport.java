package com.logisights.intelligence;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Finished deliveries in the shape the prediction service trains on, with nothing that identifies a person. */
@ApplicationScoped
public class DeliveryExport {

    private static final String HEADER = "origin_city,destination_city,parcel_type,weight_kg,length_cm,width_cm,"
            + "height_cm,pickup_point,sender_bookings_24h,booked_at,delivery_minutes";

    /* Reaching the pickup point ends a delivery there. How long the recipient takes to come is not ours to predict. */
    private static final String QUERY = """
            select p.origin_city, p.city, p.parcel_type, p.weight_kg, p.length_cm, p.width_cm, p.height_cm,
                   p.pickup_point_id is not null,
                   (select count(*) from parcels o where o.sender_id = p.sender_id
                      and o.created_at > p.created_at - interval '24 hours' and o.created_at <= p.created_at),
                   p.ready_at,
                   (select min(h.created_at) from parcel_status_history h where h.parcel_id = p.id
                      and h.status in ('READY_FOR_PICKUP', 'DELIVERED'))
            from parcels p
            where p.status = 'DELIVERED' and p.ready_at is not null
            order by p.ready_at
            """;

    @Inject
    EntityManager entityManager;

    @SuppressWarnings("unchecked")
    public String csv() {
        List<Object[]> rows = entityManager.createNativeQuery(QUERY).getResultList();
        return Stream.concat(Stream.of(HEADER), rows.stream().map(DeliveryExport::line))
                .collect(Collectors.joining("\n", "", "\n"));
    }

    /** Every value is a number, a date or one of our own codes, so none needs quoting. */
    private static String line(Object[] row) {
        Instant start = (Instant) row[9];
        Instant end = (Instant) row[10];
        String values = Stream.of(row).limit(9).map(value -> value == null ? "" : value.toString())
                .collect(Collectors.joining(","));
        return values + "," + start.truncatedTo(ChronoUnit.SECONDS) + "," + Duration.between(start, end).toMinutes();
    }
}
