package com.logisights.intelligence;

import com.logisights.common.ParcelCity;
import com.logisights.intelligence.client.PredictionApi;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.InternalServerErrorException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Answers for the prediction service in tests: 40 kg is unusual, 13 kg breaks it, and it does not know Kisumu. */
@Path("/prediction-stub")
@ApplicationScoped
public class PredictionStub {

    @POST
    @Path("/predict/eta")
    public Map<String, Object> estimate(@HeaderParam("X-Service-Key") String key, PredictionApi.Booking booking) {
        check(key, booking);
        Map<String, Object> reply = new HashMap<>(Map.of("modelVersion", "stub"));
        reply.put("estimate", booking.destinationCity() == ParcelCity.KISUMU
                ? null : Map.of("minutes", 90, "lowMinutes", 60, "highMinutes", 120));
        return reply;
    }

    @POST
    @Path("/score/anomaly")
    public Map<String, Object> score(@HeaderParam("X-Service-Key") String key, PredictionApi.Booking booking) {
        check(key, booking);
        boolean unusual = booking.weightKg().intValue() == 40;
        return Map.of("score", 0.7, "flagged", unusual, "modelVersion", "stub",
                "reasons", unusual ? List.of("Unusually heavy", booking.senderBookings24h() + " bookings today") : List.of());
    }

    private static void check(String key, PredictionApi.Booking booking) {
        if (!"test-key".equals(key)) {
            throw new NotAuthorizedException("key");
        }
        if (booking.weightKg().intValue() == 13) {
            throw new InternalServerErrorException();
        }
    }
}
